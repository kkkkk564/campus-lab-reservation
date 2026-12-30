-- A row exists even while a slot is free. Its primary key is the lock target.
CREATE TABLE reservation_slot (
    lab_id BIGINT NOT NULL,
    slot_date DATE NOT NULL,
    start_time VARCHAR(10) NOT NULL,
    PRIMARY KEY (lab_id, slot_date, start_time),
    CONSTRAINT fk_slot_lab FOREIGN KEY (lab_id) REFERENCES lab(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

INSERT INTO reservation_slot (lab_id, slot_date, start_time)
SELECT DISTINCT lab_id, `date`, start_time FROM reservation
WHERE status IN ('PENDING', 'APPROVED') AND `date` >= CURRENT_DATE;

-- Inactive history has NULL here, so it never blocks a new application.
ALTER TABLE reservation
    ADD COLUMN active_start VARCHAR(10) GENERATED ALWAYS AS (
        CASE WHEN status IN ('PENDING', 'APPROVED') THEN start_time END
    ) VIRTUAL,
    ADD UNIQUE KEY uq_active_slot (lab_id, `date`, active_start);
