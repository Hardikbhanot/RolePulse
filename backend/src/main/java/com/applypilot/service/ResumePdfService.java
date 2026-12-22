package com.applypilot.service;

import com.applypilot.model.CandidateProfile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ResumePdfService {

    private static final Path EXPORT_DIR = Path.of("exports").toAbsolutePath().normalize();
    private static final Color TEXT_BLACK = new Color(10, 10, 10);
    private static final Color LINK_BLUE = new Color(37, 99, 235);
    private static final Pattern MD_LINK_PATTERN = Pattern.compile("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)");

    @Value("${rolepulse.resume.use-original-for-all:false}")
    private boolean useOriginalForAll;

    public record StoredResumeFiles(Path pdfPath, Path mdPath, byte[] pdfBytes) {}

    public boolean isUseOriginalForAll() {
        return useOriginalForAll;
    }

    public Optional<byte[]> getUserOriginalPdfBytes(CandidateProfile profile) {
        if (profile != null && profile.getOriginalCvPdf() != null && profile.getOriginalCvPdf().length > 0) {
            return Optional.of(profile.getOriginalCvPdf());
        }
        return Optional.empty();
    }

    public StoredResumeFiles exportAndStoreResume(Long applicationId, String company, String markdown, CandidateProfile profile) throws IOException {
        Files.createDirectories(EXPORT_DIR);
        String safeCompany = (company == null ? "company" : company.replaceAll("[^a-zA-Z0-9_-]", "_"));
        Path pdfPath = EXPORT_DIR.resolve("resume-" + applicationId + "-" + safeCompany + ".pdf");
        Path mdPath = EXPORT_DIR.resolve("resume-" + applicationId + "-" + safeCompany + ".md");

        byte[] pdfBytes = (useOriginalForAll && getUserOriginalPdfBytes(profile).isPresent())
                ? getUserOriginalPdfBytes(profile).get()
                : renderPdfBytes(markdown);
        Files.write(pdfPath, pdfBytes);
        Files.writeString(mdPath, markdown == null ? "" : markdown, StandardCharsets.UTF_8);

        return new StoredResumeFiles(pdfPath, mdPath, pdfBytes);
    }

    public Path exportTailoredResumePdf(Long applicationId, String company, String markdown, CandidateProfile profile) throws IOException {
        return exportAndStoreResume(applicationId, company, markdown, profile).pdfPath();
    }

    public byte[] renderPdfBytes(String markdown) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD);
            PDType1Font italic = new PDType1Font(Standard14Fonts.FontName.TIMES_ITALIC);

            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);

            float marginX = 36f;
            float marginTop = 28f;
            float marginBottom = 24f;
            float pageWidth = page.getMediaBox().getWidth();
            float usableWidth = pageWidth - 2 * marginX;
            float y = page.getMediaBox().getHeight() - marginTop;

            PDPageContentStream cs = new PDPageContentStream(doc, page);
            String[] rawLines = (markdown == null ? "" : markdown).split("\\r?\\n");

            boolean seenName = false;
            boolean nextIsContact = false;
            String currentSection = "";

            for (String raw : rawLines) {
                String line = sanitizeWinAnsi(raw.trim());
                if (line.startsWith("<!--") && line.endsWith("-->")) {
                    continue;
                }

                if (line.startsWith("# ") && !seenName) {
                    seenName = true;
                    nextIsContact = true;
                    String name = line.substring(2).trim();
                    float fontSize = 16f;
                    float textWidth = bold.getStringWidth(name) / 1000f * fontSize;
                    float cx = (pageWidth - textWidth) / 2f;

                    cs.beginText();
                    cs.setNonStrokingColor(TEXT_BLACK);
                    cs.setFont(bold, fontSize);
                    cs.newLineAtOffset(cx, y);
                    cs.showText(name);
                    cs.endText();
                    y -= 15f;
                    continue;
                }

                if (nextIsContact && !line.isEmpty() && !line.startsWith("#")) {
                    nextIsContact = false;
                    float fontSize = 8.7f;
                    List<StyledSpan> spans = parseInlineSpans(line);
                    float totalW = measureSpans(spans, regular, bold, italic, fontSize);
                    float cx = Math.max(marginX, (pageWidth - totalW) / 2f);
                    drawSpans(page, cs, spans, regular, bold, italic, fontSize, cx, y);
                    y -= 13f;
                    continue;
                }
                nextIsContact = false;

                if (line.isEmpty()) {
                    continue;
                }

                if (line.startsWith("## ")) {
                    currentSection = line.substring(3).trim().toUpperCase();
                    y -= 4f;
                    if (y < marginBottom + 30f) {
                        cs.close();
                        page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        cs = new PDPageContentStream(doc, page);
                        y = page.getMediaBox().getHeight() - marginTop;
                    }
                    float fontSize = 9.8f;
                    cs.beginText();
                    cs.setNonStrokingColor(TEXT_BLACK);
                    cs.setFont(bold, fontSize);
                    cs.newLineAtOffset(marginX, y);
                    cs.showText(currentSection);
                    cs.endText();

                    y -= 2.8f;
                    cs.setStrokingColor(TEXT_BLACK);
                    cs.setLineWidth(0.7f);
                    cs.moveTo(marginX, y);
                    cs.lineTo(pageWidth - marginX, y);
                    cs.stroke();
                    y -= 10.5f;
                    continue;
                }

                if (line.startsWith("### ")) {
                    if (y < marginBottom + 22f) {
                        cs.close();
                        page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        cs = new PDPageContentStream(doc, page);
                        y = page.getMediaBox().getHeight() - marginTop;
                    }
                    String content = line.substring(4).trim();
                    String leftRaw = content;
                    String rightRaw = "";
                    int lastPipe = content.lastIndexOf('|');
                    if (lastPipe > 0) {
                        String candidateRight = content.substring(lastPipe + 1).trim();
                        if (candidateRight.contains("202") || candidateRight.contains("Present")
                                || candidateRight.contains("CGPA") || candidateRight.contains("Website Link")
                                || candidateRight.startsWith("[")) {
                            leftRaw = content.substring(0, lastPipe).trim();
                            rightRaw = candidateRight;
                        }
                    }

                    float fontSize = 9.2f;
                    List<StyledSpan> leftSpans = parseInlineSpans(leftRaw);
                    drawSpans(page, cs, leftSpans, regular, bold, italic, fontSize, marginX, y);

                    if (!rightRaw.isEmpty()) {
                        List<StyledSpan> rightSpans = parseInlineSpans(rightRaw);
                        float rWidth = measureSpans(rightSpans, regular, bold, italic, fontSize);
                        drawSpans(page, cs, rightSpans, regular, bold, italic, fontSize, pageWidth - marginX - rWidth, y);
                    }
                    y -= 10.5f;
                    continue;
                }

                if ((line.startsWith("**") && line.endsWith("**") && !line.contains(" | "))
                        || ("EDUCATION".equals(currentSection) && !line.startsWith("- "))) {
                    String leftRaw = line;
                    String rightRaw = "";
                    int lastPipe = line.lastIndexOf('|');
                    if (lastPipe > 0) {
                        leftRaw = line.substring(0, lastPipe).trim();
                        rightRaw = line.substring(lastPipe + 1).trim();
                    }
                    float fontSize = 9.2f;
                    List<StyledSpan> leftSpans = parseInlineSpans(leftRaw);
                    drawSpans(page, cs, leftSpans, regular, bold, italic, fontSize, marginX, y);
                    if (!rightRaw.isEmpty()) {
                        List<StyledSpan> rightSpans = parseInlineSpans(rightRaw);
                        float rWidth = measureSpans(rightSpans, regular, bold, italic, fontSize);
                        drawSpans(page, cs, rightSpans, regular, bold, italic, fontSize, pageWidth - marginX - rWidth, y);
                    }
                    y -= 10.5f;
                    continue;
                }

                if ("SKILLS".equals(currentSection) && !line.startsWith("- ") && !line.startsWith("* ")) {
                    float fontSize = 8.9f;
                    float leading = 10.5f;
                    float skillsIndent = 30f;
                    List<StyledSpan> spans = parseInlineSpans(line);
                    List<List<StyledSpan>> wrapped = wrapStyledSpans(spans, regular, bold, italic, fontSize, usableWidth - skillsIndent);
                    for (List<StyledSpan> wLine : wrapped) {
                        drawSpans(page, cs, wLine, regular, bold, italic, fontSize, marginX + skillsIndent, y);
                        y -= leading;
                    }
                    continue;
                }

                boolean isBullet = line.startsWith("- ") || line.startsWith("* ");
                String textBody = isBullet ? line.substring(2).trim() : line;
                float fontSize = 8.8f;
                float leading = 10.2f;
                float bulletX = marginX + 3f;
                float textX = isBullet ? marginX + 15f : marginX;
                float wrapWidth = pageWidth - marginX - textX;

                List<List<StyledSpan>> wrappedLines = wrapStyledSpans(parseInlineSpans(textBody), regular, bold, italic, fontSize, wrapWidth);
                for (int li = 0; li < wrappedLines.size(); li++) {
                    if (y < marginBottom + 10f) {
                        cs.close();
                        page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        cs = new PDPageContentStream(doc, page);
                        y = page.getMediaBox().getHeight() - marginTop;
                    }
                    if (isBullet && li == 0) {
                        cs.beginText();
                        cs.setNonStrokingColor(TEXT_BLACK);
                        cs.setFont(regular, fontSize);
                        cs.newLineAtOffset(bulletX, y);
                        cs.showText("\u2022");
                        cs.endText();
                    }
                    drawSpans(page, cs, wrappedLines.get(li), regular, bold, italic, fontSize, textX, y);
                    y -= leading;
                }
            }
            cs.close();
            doc.save(baos);
            return baos.toByteArray();
        }
    }

    private record StyledSpan(String text, boolean bold, boolean italic, String url) {}

    private List<StyledSpan> parseInlineSpans(String input) {
        List<StyledSpan> out = new ArrayList<>();
        Matcher m = MD_LINK_PATTERN.matcher(input);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) {
                parseBoldAndItalic(input.substring(last, m.start()), null, out);
            }
            out.add(new StyledSpan(m.group(1), false, false, m.group(2)));
            last = m.end();
        }
        if (last < input.length()) {
            parseBoldAndItalic(input.substring(last), null, out);
        }
        return out;
    }

    private void parseBoldAndItalic(String text, String url, List<StyledSpan> out) {
        int idx = 0;
        while (idx < text.length()) {
            int boldStart = text.indexOf("**", idx);
            int italicStart = text.indexOf("*", idx);
            if (boldStart >= 0 && (italicStart < 0 || boldStart <= italicStart)) {
                if (boldStart > idx) {
                    out.add(new StyledSpan(text.substring(idx, boldStart), false, false, url));
                }
                int boldEnd = text.indexOf("**", boldStart + 2);
                if (boldEnd < 0) {
                    out.add(new StyledSpan(text.substring(boldStart + 2), true, false, url));
                    break;
                }
                out.add(new StyledSpan(text.substring(boldStart + 2, boldEnd), true, false, url));
                idx = boldEnd + 2;
            } else if (italicStart >= 0) {
                if (italicStart > idx) {
                    out.add(new StyledSpan(text.substring(idx, italicStart), false, false, url));
                }
                int italicEnd = text.indexOf("*", italicStart + 1);
                if (italicEnd < 0) {
                    out.add(new StyledSpan(text.substring(italicStart + 1), false, true, url));
                    break;
                }
                out.add(new StyledSpan(text.substring(italicStart + 1, italicEnd), false, true, url));
                idx = italicEnd + 1;
            } else {
                out.add(new StyledSpan(text.substring(idx), false, false, url));
                break;
            }
        }
    }

    private PDType1Font pickFont(StyledSpan span, PDType1Font regular, PDType1Font bold, PDType1Font italic) {
        if (span.bold()) return bold;
        if (span.italic()) return italic;
        return regular;
    }

    private float measureSpans(List<StyledSpan> spans, PDType1Font regular, PDType1Font bold, PDType1Font italic, float fontSize) throws IOException {
        float w = 0f;
        for (StyledSpan s : spans) {
            w += pickFont(s, regular, bold, italic).getStringWidth(s.text()) / 1000f * fontSize;
        }
        return w;
    }

    private void drawSpans(PDPage page, PDPageContentStream cs, List<StyledSpan> spans,
                           PDType1Font regular, PDType1Font bold, PDType1Font italic,
                           float fontSize, float startX, float y) throws IOException {
        float x = startX;
        for (StyledSpan s : spans) {
            if (s.text().isEmpty()) continue;
            PDType1Font f = pickFont(s, regular, bold, italic);
            float w = f.getStringWidth(s.text()) / 1000f * fontSize;

            cs.beginText();
            cs.setNonStrokingColor(s.url() != null ? LINK_BLUE : TEXT_BLACK);
            cs.setFont(f, fontSize);
            cs.newLineAtOffset(x, y);
            cs.showText(s.text());
            cs.endText();

            if (s.url() != null) {
                PDAnnotationLink link = new PDAnnotationLink();
                PDBorderStyleDictionary border = new PDBorderStyleDictionary();
                border.setWidth(0);
                link.setBorderStyle(border);
                link.setRectangle(new PDRectangle(x, y - 2f, w, fontSize + 2f));
                PDActionURI action = new PDActionURI();
                action.setURI(s.url());
                link.setAction(action);
                page.getAnnotations().add(link);
            }
            x += w;
        }
    }

    private List<List<StyledSpan>> wrapStyledSpans(List<StyledSpan> spans, PDType1Font regular,
                                                   PDType1Font bold, PDType1Font italic,
                                                   float fontSize, float maxWidth) throws IOException {
        List<List<StyledSpan>> lines = new ArrayList<>();
        List<StyledSpan> currentLine = new ArrayList<>();
        float currentWidth = 0f;

        for (StyledSpan seg : spans) {
            PDType1Font font = pickFont(seg, regular, bold, italic);
            String[] tokens = seg.text().split("(?<=\\s)|(?=\\s)");
            for (String token : tokens) {
                if (token.isEmpty()) continue;
                float w = font.getStringWidth(token) / 1000f * fontSize;
                if (currentWidth + w > maxWidth && !currentLine.isEmpty() && !token.isBlank()) {
                    lines.add(currentLine);
                    currentLine = new ArrayList<>();
                    currentWidth = 0f;
                    if (token.isBlank()) continue;
                }
                if (currentLine.isEmpty() && token.isBlank()) continue;
                currentLine.add(new StyledSpan(token, seg.bold(), seg.italic(), seg.url()));
                currentWidth += w;
            }
        }
        if (!currentLine.isEmpty()) {
            lines.add(currentLine);
        }
        return lines;
    }

    private String sanitizeWinAnsi(String s) {
        return s.replace("·", "|")
                .replace("—", "\u2013")
                .replace("’", "'")
                .replace("‘", "'")
                .replace("“", "\"")
                .replace("”", "\"")
                .replaceAll("[^\\x20-\\x7E\\u2013\\u2022]", " ");
    }
}
