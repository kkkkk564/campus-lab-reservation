import com.campus.lab.LabSystemApplication;
import com.campus.lab.common.BizException;
import com.campus.lab.common.ReservationSlots;
import com.campus.lab.dto.ReservationCreateRequest;
import com.campus.lab.dto.ReviewRequest;
import com.campus.lab.entity.Lab;
import com.campus.lab.repository.LabRepository;
import com.campus.lab.repository.UserRepository;
import com.campus.lab.service.ReservationService;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;

/** Run only on an isolated, seeded database. Each round creates a new lab. */
class ReservationBench {
    static final int CLIENTS = 100;
    static final LocalDate DAY = LocalDate.now().plusDays(1);
    static final Path UPLOADS = Path.of("backend/target/bench-uploads").toAbsolutePath();
    static final String URL = "jdbc:mysql://127.0.0.1:34729/reservation_bench"
            + "?allowPublicKeyRetrieval=true&useSSL=false";
    final ReservationService service;
    final JdbcTemplate db;
    final LabRepository labs;
    final UserRepository users;
    final long user;
    final String key;

    ReservationBench(org.springframework.context.ApplicationContext ctx) throws Exception {
        service = ctx.getBean(ReservationService.class);
        db = ctx.getBean(JdbcTemplate.class);
        labs = ctx.getBean(LabRepository.class);
        users = ctx.getBean(UserRepository.class);
        user = users.findByUsername("student7").orElseThrow().getId();
        key = attachment(user);
    }

    String attachment(long uid) throws Exception {
        String name = "u" + uid + "_" + UUID.randomUUID().toString().replace("-", "") + ".pdf";
        Files.createDirectories(UPLOADS);
        Files.writeString(UPLOADS.resolve(name), "%PDF-1.4");
        return name;
    }

    long newLab() {
        Lab lab = new Lab();
        lab.setCode("bench-" + UUID.randomUUID().toString().substring(0, 12));
        lab.setName("Test");
        lab.setBuilding("Test");
        lab.setRoom("101");
        lab.setCategory("Test");
        lab.setCapacity(40);
        lab.setStatus("OPEN");
        lab.setOpenTime("08:00");
        lab.setCloseTime("22:00");
        labs.insert(lab);
        return lab.getId();
    }

    ReservationCreateRequest request(long lab, int i, String file) {
        var slot = ReservationSlots.all().get(i % 5);
        return new ReservationCreateRequest(lab, "Test", "benchmark", DAY.plusDays(i / 5),
                slot.start(), slot.end(), 1, file, "consent.pdf");
    }

    int race(String name, int n, IntConsumer action) throws Exception {
        var pool = Executors.newFixedThreadPool(n);
        var ready = new CountDownLatch(n);
        var start = new CountDownLatch(1);
        var tasks = new ArrayList<Future<Boolean>>();
        long[] latency = new long[n];
        try {
            for (int i = 0; i < n; i++) {
                int index = i;
                tasks.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    long t = System.nanoTime();
                    try {
                        action.accept(index);
                        return true;
                    } catch (BizException expected) {
                        return false;
                    } finally {
                        latency[index] = System.nanoTime() - t;
                    }
                }));
            }
            if (!ready.await(30, TimeUnit.SECONDS)) throw new AssertionError("start timeout");
            long t = System.nanoTime();
            start.countDown();
            int success = 0;
            for (var task : tasks) if (task.get(45, TimeUnit.SECONDS)) success++;
            double seconds = (System.nanoTime() - t) / 1e9;
            Arrays.sort(latency);
            System.out.printf(Locale.ROOT, "BENCH %s ok=%d rps=%.1f p95=%.2fms%n",
                    name, success, n / seconds, latency[(int) Math.ceil(n * .95) - 1] / 1e6);
            return success;
        } finally {
            pool.shutdownNow();
        }
    }

    void check(long lab, int expected) {
        var counts = db.queryForList("""
                SELECT COUNT(*) FROM reservation WHERE lab_id=? AND status IN ('PENDING','APPROVED')
                GROUP BY `date`, start_time
                """, Long.class, lab);
        if (counts.size() != expected || counts.stream().anyMatch(c -> c != 1)) {
            throw new AssertionError("active records " + counts);
        }
    }

    void run() throws Exception {
        for (int round = 0; round <= 5; round++) {
            for (int slots : List.of(1, 60)) {
                long lab = newLab();
                int ok = race(round + "/" + slots, CLIENTS,
                        i -> service.create(user, request(lab, i % slots, key)));
                check(lab, slots);
                if (ok != slots) throw new AssertionError("success count " + ok);
            }
        }
        for (int i = 0; i < 20; i++) {
            long lab = newLab();
            long id = service.create(user, request(lab, 0, key)).id();
            race("cancel-review", 2, k -> {
                if (k == 0) service.cancel(user, "STUDENT", id);
                else service.review("admin", id, new ReviewRequest("approve", "ok"));
            });
            String status = db.queryForObject("SELECT status FROM reservation WHERE id=?", String.class, id);
            System.out.println("FINAL " + status);
            if (!"CANCELLED".equals(status)) throw new AssertionError(status);
        }
    }

    void assertStatus(long id, String expected) {
        String actual = db.queryForObject("SELECT status FROM reservation WHERE id=?", String.class, id);
        if (!expected.equals(actual)) throw new AssertionError(id + " expected " + expected + " got " + actual);
    }

    // Keep the first slot locked until the second request commits on another connection.
    void independentSlots() throws Exception {
        long lab = newLab();
        service.create(user, request(lab, 0, key));
        var executor = Executors.newSingleThreadExecutor();
        try (var connection = db.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var query = connection.prepareStatement("""
                    SELECT lab_id FROM reservation_slot
                    WHERE lab_id=? AND slot_date=? AND start_time=? FOR UPDATE
                    """)) {
                query.setLong(1, lab);
                query.setObject(2, DAY);
                query.setString(3, ReservationSlots.all().get(0).start());
                if (!query.executeQuery().next()) throw new AssertionError("missing slot");
                executor.submit(() -> service.create(user, request(lab, 1, key))).get(5, TimeUnit.SECONDS);
                check(lab, 2);
            } finally {
                connection.rollback();
            }
        } finally {
            executor.shutdownNow();
        }
        System.out.println("INDEPENDENT SLOTS OK");
    }

    void queueChecks() throws Exception {
        long first = users.findByUsername("student1").orElseThrow().getId();
        long second = users.findByUsername("student2").orElseThrow().getId();
        String a = attachment(first);
        String b = attachment(second);
        long lab = newLab();
        long owner = service.create(user, request(lab, 0, key)).id();
        if (race("duplicate", 100, i -> service.joinWaitlist(first, request(lab, 0, a))) != 1) {
            throw new AssertionError("duplicate queue entries");
        }
        long one = db.queryForObject("SELECT id FROM reservation WHERE lab_id=? AND status='WAITLISTED'", Long.class, lab);
        long two = service.joinWaitlist(second, request(lab, 0, b)).id();
        if (race("duplicate-cancel", 100, i -> service.cancel(user, "STUDENT", owner)) != 1) {
            throw new AssertionError("duplicate cancellation");
        }
        assertStatus(one, "PENDING");
        assertStatus(two, "WAITLISTED");
        check(lab, 1);
        service.review("admin", one, new ReviewRequest("approve", "ok"));
        service.review("admin", one, new ReviewRequest("reject", "revoked"));
        assertStatus(two, "PENDING");
        service.cancel(second, "STUDENT", two);
        check(lab, 0);

        long another = newLab();
        long original = service.create(user, request(another, 0, key)).id();
        long left = service.joinWaitlist(first, request(another, 0, a)).id();
        service.cancel(first, "STUDENT", left);
        long winner = service.joinWaitlist(second, request(another, 0, b)).id();
        race("release-new", 100, i -> {
            if (i == 0) service.review("admin", original, new ReviewRequest("reject", "invalid"));
            else service.create(user, request(another, 0, key));
        });
        assertStatus(left, "CANCELLED");
        assertStatus(winner, "PENDING");
        check(another, 1);

        long invalid = newLab();
        long holder = service.create(user, request(invalid, 0, key)).id();
        long skipped = service.joinWaitlist(first, request(invalid, 0, a)).id();
        long eligible = service.joinWaitlist(second, request(invalid, 0, b)).id();
        Files.delete(UPLOADS.resolve(a));
        service.cancel(user, "STUDENT", holder);
        assertStatus(skipped, "CANCELLED");
        assertStatus(eligible, "PENDING");
        check(invalid, 1);
        long expiring = newLab();
        service.create(user, request(expiring, 0, key));
        long stale = service.joinWaitlist(second, request(expiring, 0, b)).id();
        db.update("UPDATE reservation SET `date`=? WHERE lab_id=?", DAY.minusDays(2), expiring);
        service.expireWaitlist();
        assertStatus(stale, "CANCELLED");
        System.out.println("QUEUE OK");
    }

    public static void main(String[] args) throws Exception {
        try (var ctx = SpringApplication.run(LabSystemApplication.class,
                "--server.address=127.0.0.1", "--server.port=0", "--spring.datasource.url=" + URL,
                "--spring.datasource.username=root", "--spring.datasource.password=" + Objects.requireNonNull(System.getenv("MYSQL_PWD")),
                "--jwt.secret=" + UUID.randomUUID() + UUID.randomUUID(),
                "--app.upload-dir=" + UPLOADS, "--spring.datasource.hikari.maximum-pool-size=10")) {
            var bench = new ReservationBench(ctx);
            bench.run();
            if (Arrays.asList(args).contains("queue")) {
                bench.independentSlots();
                bench.queueChecks();
            }
        }
    }
}
