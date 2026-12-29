package com.campus.lab.service;

import com.campus.lab.common.BizException;
import com.campus.lab.dto.DeviceDTO;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 故障设备清单 PDF 生成。
 *
 * 为什么放在服务端渲染，而不是前端 jsPDF：
 * PDF 里的中文必须嵌入 CJK 字体，浏览器端要么打包几 MB 的字库，要么把整页转成位图；
 * 服务端可以直接嵌入系统中文字体，文字可选中、PDF 体积也只有几十 KB。
 *
 * 字体按候选列表探测（Windows 黑体/宋体 → Linux 文泉驿/Noto → macOS 苹方），
 * 都找不到时给出明确的业务提示（BizException），而不是抛 500。
 */
@Service
public class DevicePdfService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 候选字体：含 .ttc 的写法用 "路径,索引" 指定集合中的第几个字体。 */
    private static final String[] FONT_CANDIDATES = {
            "C:/Windows/Fonts/simhei.ttf",
            "C:/Windows/Fonts/simsun.ttc,0",
            "C:/Windows/Fonts/msyh.ttc,0",
            "C:/Windows/Fonts/simkai.ttf",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc,0",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc,0",
            "/System/Library/Fonts/PingFang.ttc,0"
    };

    private static final Color INK = new Color(0x1E, 0x23, 0x2C);
    private static final Color MUTED = new Color(0x5B, 0x64, 0x72);
    private static final Color LINE = new Color(0xE3, 0xE8, 0xF0);
    private static final Color HEAD_BG = new Color(0xEE, 0xF3, 0xFF);
    private static final Color STRIPE_BG = new Color(0xF8, 0xFA, 0xFF);

    /**
     * 渲染故障设备清单 PDF（A4 横向，表格自动分页并重复表头）。
     *
     * 入参由 {@code DeviceService.faults()} 提供，已按报修时间升序排好，本方法不再排序，
     * 避免出现「界面与 PDF 顺序不一致」的第二种口径。
     *
     * 空列表也照常出一页 PDF（带一句「当前没有…」的说明），而不是抛异常或返回 0 字节：
     * 前端点「下载」拿到的是一个能打开的文件，不需要为「恰巧没有故障设备」特判。
     *
     * 返回字节数组而不是写临时文件：文件只有几十 KB，直接在内存里交给 HttpServletResponse，
     * 省掉落盘、清理和并发同名的问题。
     *
     * 副作用：无持久化写操作；失败时抛 BizException（400），提示检查字体配置。
     */
    public byte[] renderFaultDevices(List<DeviceDTO> devices) {
        // 页边距依次为 左/右/上/下：下边距特意留到 42pt，给页脚留出位置（页脚画在 bottom-16 处）
        Document document = new Document(PageSize.A4.rotate(), 32, 32, 34, 42);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            BaseFont base = loadChineseFont();
            PdfWriter writer = PdfWriter.getInstance(document, out);
            writer.setPageEvent(new Footer(base));
            document.open();

            Paragraph title = new Paragraph("校园实验室故障设备报修清单", new Font(base, 18, Font.BOLD, INK));
            title.setAlignment(Element.ALIGN_CENTER);
            title.setSpacingAfter(6f);
            document.add(title);

            long faulty = devices.stream().filter(d -> "FAULTY".equals(d.status())).count();
            // 入参只可能有两种状态（FAULTY / REPAIRING），用总数减去故障数即可，不必再遍历一遍
            long repairing = devices.size() - faulty;
            String stamp = LocalDateTime.now().format(TIME);
            Paragraph meta = new Paragraph(
                    "导出时间：" + stamp + "　　共 " + devices.size() + " 台（故障 " + faulty + " 台 / 维修中 " + repairing + " 台）",
                    new Font(base, 10, Font.NORMAL, MUTED));
            meta.setAlignment(Element.ALIGN_CENTER);
            meta.setSpacingAfter(16f);
            document.add(meta);

            if (devices.isEmpty()) {
                Paragraph empty = new Paragraph("当前没有处于「故障」或「维修中」状态的设备。",
                        new Font(base, 12, Font.NORMAL, MUTED));
                empty.setAlignment(Element.ALIGN_CENTER);
                empty.setSpacingBefore(24f);
                document.add(empty);
            } else {
                document.add(buildTable(devices, base));
            }

            document.close();
            return out.toByteArray();
        } catch (DocumentException e) {
            // 走到这里基本是字体或版面问题（例如嵌入失败），统一翻译成可读的业务提示
            throw new BizException("生成 PDF 失败，请检查服务器的中文字体配置");
        } finally {
            if (document.isOpen()) {
                try {
                    document.close();
                } catch (Exception ignored) {
                    // 关闭失败无需再抛，主流程已有结果
                }
            }
        }
    }

    /**
     * 列宽用相对比例（new float[]{...}，合计 100）而不是磅值：换纸张/边距时不会把某一列挤没。
     *
     * {@code setHeaderRows(1)} 是「表头跨页重复」的实现关键：它把第 1 行登记成表头行，
     * 之后 iText 每次自动换页都会把这一行重绘一遍；代码在填充单元格之前就调用。
     *
     * 斑马纹按「数据行的奇偶」上色（不含表头），分页后条纹可能重新起头，
     * 这里优先保证单页内可读性，不强求跨页连续。
     */
    private PdfPTable buildTable(List<DeviceDTO> devices, BaseFont base) {
        Font headFont = new Font(base, 9.5f, Font.BOLD, INK);
        Font bodyFont = new Font(base, 9f, Font.NORMAL, INK);

        PdfPTable table = new PdfPTable(new float[]{4f, 14f, 11f, 12f, 7f, 8f, 12f, 32f});
        table.setWidthPercentage(100);
        table.setHeaderRows(1);

        for (String header : new String[]{"序号", "设备名称", "型号", "所属实验室", "状态", "报修人", "报修时间", "故障描述"}) {
            table.addCell(headCell(header, headFont));
        }

        int index = 0;
        for (DeviceDTO d : devices) {
            index++;
            boolean stripe = index % 2 == 0;
            table.addCell(bodyCell(String.valueOf(index), bodyFont, Element.ALIGN_CENTER, stripe));
            table.addCell(bodyCell(d.name(), bodyFont, Element.ALIGN_LEFT, stripe));
            table.addCell(bodyCell(d.model(), bodyFont, Element.ALIGN_LEFT, stripe));
            table.addCell(bodyCell(d.labName(), bodyFont, Element.ALIGN_LEFT, stripe));
            table.addCell(bodyCell(statusText(d.status()), bodyFont, Element.ALIGN_CENTER, stripe));
            table.addCell(bodyCell(d.reportBy(), bodyFont, Element.ALIGN_CENTER, stripe));
            table.addCell(bodyCell(formatTime(d.reportAt()), bodyFont, Element.ALIGN_CENTER, stripe));
            table.addCell(bodyCell(d.faultDesc(), bodyFont, Element.ALIGN_LEFT, stripe));
        }
        return table;
    }

    /** 表头单元格：浅蓝底 + 居中 + 加粗，边框统一用极浅的 LINE 色，避免表格显得笨重。 */
    private PdfPCell headCell(String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(HEAD_BG);
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPaddingTop(7f);
        cell.setPaddingBottom(7f);
        cell.setBorderColor(LINE);
        return cell;
    }

    /** 数据单元格：空值统一显示成「—」，否则报修人/描述为空时表格会塌成一条细线，看不出缺数据。 */
    private PdfPCell bodyCell(String text, Font font, int align, boolean stripe) {
        String value = (text == null || text.isBlank()) ? "—" : text;
        PdfPCell cell = new PdfPCell(new Phrase(value, font));
        cell.setHorizontalAlignment(align);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(6f);
        cell.setBorderColor(LINE);
        if (stripe) {
            cell.setBackgroundColor(STRIPE_BG);
        }
        return cell;
    }

    /**
     * 探测系统中文字体并嵌入 PDF。
     *
     * 候选列表覆盖 Windows（黑体/宋体/雅黑/楷体）、Linux（文泉驿/Noto CJK）、macOS（苹方）；
     * 带逗号的写法是 .ttc 字体集合的「路径,索引」，BaseFont.createFont 需要原样传这个字符串，
     * 因此先用逗号前的路径做存在性判断，再把整串交给 createFont。
     *
     * 必须用 IDENTITY_H + EMBEDDED：前者按 Unicode 编码（否则中文全是乱码），
     * 后者把字库子集嵌进 PDF，换台机器打开才不会掉字。
     * 某个候选存在但加载失败（损坏、权限不足）时继续试下一个；
     * 全都不行才抛 BizException——这是部署环境问题，给 400 让运维看懂，
     * 而不是抛 500 让人以为代码有 bug。
     */
    private BaseFont loadChineseFont() {
        for (String candidate : FONT_CANDIDATES) {
            String path = candidate.contains(",") ? candidate.substring(0, candidate.indexOf(',')) : candidate;
            if (!Files.isRegularFile(Path.of(path))) {
                continue;
            }
            try {
                return BaseFont.createFont(candidate, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
            } catch (Exception ignored) {
                // 该候选字体不可用，继续尝试下一个
            }
        }
        throw new BizException("服务器缺少中文字体，无法导出 PDF（请安装黑体或宋体）");
    }

    /** 状态英文码转中文；未知取值原样输出，方便发现「库里冒出了新状态」。 */
    private static String statusText(String status) {
        if (status == null) {
            return "—";
        }
        return switch (status) {
            case "FAULTY" -> "故障";
            case "REPAIRING" -> "维修中";
            case "NORMAL" -> "正常";
            case "SCRAPPED" -> "已报废";
            default -> status;
        };
    }

    /** 报修时间按 yyyy-MM-dd HH:mm 输出，空值显示「—」（历史数据可能没有报修时间）。 */
    private static String formatTime(LocalDateTime time) {
        return time == null ? "—" : time.format(TIME);
    }

    /**
     * 页脚：左侧系统名、右侧页码。
     *
     * 用 {@link PdfPageEventHelper} 的 {@code onEndPage} 逐页绘制：页码要等排版完才知道，
     * 写不到正文里；坐标取 {@code document.bottom() - 16}，正好落在下边距（42pt）之内，
     * 既不会压到表格，也不会跑到纸张外被裁掉。
     */
    private static final class Footer extends PdfPageEventHelper {
        private final Font font;

        private Footer(BaseFont base) {
            this.font = new Font(base, 8, Font.NORMAL, MUTED);
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte canvas = writer.getDirectContent();
            ColumnText.showTextAligned(canvas, Element.ALIGN_LEFT,
                    new Phrase("校园实验室资源预约与状态监控系统", font),
                    document.left(), document.bottom() - 16, 0);
            ColumnText.showTextAligned(canvas, Element.ALIGN_RIGHT,
                    new Phrase("第 " + writer.getPageNumber() + " 页", font),
                    document.right(), document.bottom() - 16, 0);
        }
    }
}
