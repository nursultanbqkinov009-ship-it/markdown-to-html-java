import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MarkdownToHtmlConverter {

    private static final Pattern CODE_INLINE_PATTERN = Pattern.compile("`([^`]+)`");
    private static final Pattern LINK_PATTERN = Pattern.compile("\\[([^\\[\\]]+)\\]\\(([^\\(\\)\\s]+)\\)");
    private static final Pattern BOLD_PATTERN = Pattern.compile("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*");
    private static final Pattern ITALIC_PATTERN = Pattern.compile("\\*(?=\\S)(.+?)(?<=\\S)\\*");

    private static final Pattern HEADING_PATTERN = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern UL_PATTERN = Pattern.compile("^-\\s+(.*)$");
    private static final Pattern OL_PATTERN = Pattern.compile("^\\d+\\.\\s+(.*)$");

    // 1. Точка входа программы
    public static void main(String[] args) {
        Path inputPath = args.length >= 1 ? Path.of(args[0]) : Path.of("input_1.md");
        Path outputPath = args.length >= 2 ? Path.of(args[1]) : Path.of("output_1.html");

        try {
            if (!Files.exists(inputPath)) {
                System.err.println("Файл не найден: " + inputPath.toAbsolutePath());
                return;
            }

            String markdown = Files.readString(inputPath, StandardCharsets.UTF_8);
            String htmlResult = convertToHtml(markdown);

            if (outputPath.getParent() != null) {
                Files.createDirectories(outputPath.getParent());
            }
            Files.writeString(outputPath, htmlResult, StandardCharsets.UTF_8);

            System.out.println("Успешно сконвертировано: " + inputPath + " -> " + outputPath);
        } catch (IOException e) {
            System.err.println("Ошибка ввода-вывода: " + e.getMessage());
        }
    }

    // 2. Нормализация переводов строк (\r\n и \r -> \n)
    public static String normalizeLineEndings(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace("\r", "\n");
    }

    // 3. Основной конвейер конвертации Markdown в HTML
    public static String convertToHtml(String markdown) {
        String normalized = normalizeLineEndings(markdown);
        String[] lines = normalized.split("\n", -1);
        List<String> output = new ArrayList<>();

        boolean inCodeBlock = false;
        List<String> codeBuffer = new ArrayList<>();

        String listType = null;
        List<String> paragraphBuffer = new ArrayList<>();
        List<String> blockquoteBuffer = new ArrayList<>();

        for (String line : lines) {
            String stripped = line.trim();

            if (stripped.startsWith("```")) {
                if (!inCodeBlock) {
                    flushAll(output, paragraphBuffer, blockquoteBuffer, listType);
                    listType = null;
                    inCodeBlock = true;
                    codeBuffer.clear();
                } else {
                    inCodeBlock = false;
                    output.add(formatCodeBlock(codeBuffer));
                    codeBuffer.clear();
                }
                continue;
            }

            if (inCodeBlock) {
                codeBuffer.add(line);
                continue;
            }

            if (stripped.isEmpty()) {
                flushAll(output, paragraphBuffer, blockquoteBuffer, listType);
                listType = null;
                continue;
            }

            if (stripped.equals("---")) {
                flushAll(output, paragraphBuffer, blockquoteBuffer, listType);
                listType = null;
                output.add("<hr>");
                continue;
            }

            Matcher headingMatcher = HEADING_PATTERN.matcher(stripped);
            if (headingMatcher.matches()) {
                flushAll(output, paragraphBuffer, blockquoteBuffer, listType);
                listType = null;
                output.add(formatHeading(headingMatcher.group(1).length(), headingMatcher.group(2)));
                continue;
            }

            if (stripped.startsWith(">")) {
                flushParagraph(output, paragraphBuffer);
                if (listType != null) {
                    output.add("</" + listType + ">");
                    listType = null;
                }
                String quoteText = stripped.substring(1).replaceFirst("^\\s+", "");
                blockquoteBuffer.add(quoteText);
                continue;
            }

            Matcher ulMatcher = UL_PATTERN.matcher(stripped);
            if (ulMatcher.matches()) {
                flushParagraph(output, paragraphBuffer);
                flushBlockquote(output, blockquoteBuffer);
                if (!"ul".equals(listType)) {
                    if (listType != null) {
                        output.add("</" + listType + ">");
                    }
                    listType = "ul";
                    output.add("<ul>");
                }
                output.add("  <li>" + parseInline(ulMatcher.group(1)) + "</li>");
                continue;
            }

            Matcher olMatcher = OL_PATTERN.matcher(stripped);
            if (olMatcher.matches()) {
                flushParagraph(output, paragraphBuffer);
                flushBlockquote(output, blockquoteBuffer);
                if (!"ol".equals(listType)) {
                    if (listType != null) {
                        output.add("</" + listType + ">");
                    }
                    listType = "ol";
                    output.add("<ol>");
                }
                output.add("  <li>" + parseInline(olMatcher.group(1)) + "</li>");
                continue;
            }

            if (listType != null) {
                output.add("</" + listType + ">");
                listType = null;
            }
            flushBlockquote(output, blockquoteBuffer);
            paragraphBuffer.add(stripped);
        }

        if (inCodeBlock) {
            output.add(formatCodeBlock(codeBuffer));
        }
        flushAll(output, paragraphBuffer, blockquoteBuffer, listType);

        return wrapHtmlDocument(String.join("\n", output));
    }

    // 4. Форматирование блока кода
    private static String formatCodeBlock(List<String> codeBuffer) {
        String codeContent = escapeHtml(String.join("\n", codeBuffer));
        return "<pre><code>" + codeContent + "</code></pre>";
    }

    // 5. Форматирование заголовка H1-H6
    private static String formatHeading(int level, String rawContent) {
        int clampedLevel = Math.max(1, Math.min(6, level));
        String content = parseInline(rawContent);
        return "<h" + clampedLevel + ">" + content + "</h" + clampedLevel + ">";
    }

    // 6. Сброс всех активных буферов и открытых списков
    private static void flushAll(
            List<String> output,
            List<String> paragraphBuffer,
            List<String> blockquoteBuffer,
            String listType
    ) {
        flushParagraph(output, paragraphBuffer);
        flushBlockquote(output, blockquoteBuffer);
        if (listType != null) {
            output.add("</" + listType + ">");
        }
    }

    // 7. Сброс буфера абзаца в тег <p>
    private static void flushParagraph(List<String> output, List<String> paragraphBuffer) {
        if (!paragraphBuffer.isEmpty()) {
            String joined = String.join(" ", paragraphBuffer);
            output.add("<p>" + parseInline(joined) + "</p>");
            paragraphBuffer.clear();
        }
    }

    // 8. Сброс буфера цитаты в тег <blockquote>
    private static void flushBlockquote(List<String> output, List<String> blockquoteBuffer) {
        if (!blockquoteBuffer.isEmpty()) {
            String joined = String.join(" ", blockquoteBuffer);
            output.add("<blockquote><p>" + parseInline(joined) + "</p></blockquote>");
            blockquoteBuffer.clear();
        }
    }

    // 9. Обработка инлайн-разметки (код, ссылки, жирный, курсив)
    public static String parseInline(String text) {
        List<String> codePlaceholders = new ArrayList<>();

        Matcher codeMatcher = CODE_INLINE_PATTERN.matcher(text);
        StringBuilder afterCode = new StringBuilder();
        while (codeMatcher.find()) {
            String escapedCode = escapeHtml(codeMatcher.group(1));
            int index = codePlaceholders.size();
            codePlaceholders.add("<code>" + escapedCode + "</code>");
            codeMatcher.appendReplacement(afterCode, Matcher.quoteReplacement("\u0000CODE" + index + "\u0000"));
        }
        codeMatcher.appendTail(afterCode);

        String result = escapeRawHtmlChars(afterCode.toString());
        result = LINK_PATTERN.matcher(result).replaceAll("<a href=\"$2\">$1</a>");
        result = BOLD_PATTERN.matcher(result).replaceAll("<strong>$1</strong>");
        result = ITALIC_PATTERN.matcher(result).replaceAll("<em>$1</em>");

        return restoreCodePlaceholders(result, codePlaceholders);
    }

    // 10. Подстановка сохранённых инлайн-фрагментов кода обратно
    private static String restoreCodePlaceholders(String text, List<String> codePlaceholders) {
        String result = text;
        for (int i = 0; i < codePlaceholders.size(); i++) {
            result = result.replace("\u0000CODE" + i + "\u0000", codePlaceholders.get(i));
        }
        return result;
    }

    // 11. Полное экранирование HTML-символов (для блоков кода)
    private static String escapeHtml(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    // 12. Экранирование &, < и > в обычном тексте
    private static String escapeRawHtmlChars(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    // 13. Обёртка итогового тела в HTML-документ
    private static String wrapHtmlDocument(String body) {
        return "<!DOCTYPE html>\n" +
                "<html>\n" +
                "<head><meta charset=\"UTF-8\"><title>Converted Document</title></head>\n" +
                "<body>\n" +
                body + "\n" +
                "</body>\n" +
                "</html>";
    }
}