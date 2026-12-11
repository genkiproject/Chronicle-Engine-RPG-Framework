package com.chronicle.engine.data;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Lightweight, data-pack-safe Markdown-style formatting for CE:RF text values. */
public final class MarkdownText {
    private MarkdownText() {
    }

    public static Component parse(String source) {
        String value = source == null ? "" : source.replace("\r\n", "\n").replace('\r', '\n');
        MutableComponent result = Component.empty();
        String[] lines = value.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            result.append(parseLine(lines[index]));
            if (index + 1 < lines.length) {
                result.append(Component.literal("\n"));
            }
        }
        return result;
    }

    public static String plain(String source) {
        return parse(source).getString();
    }

    public static boolean looksLikeMarkdown(String source) {
        if (source == null || source.isBlank()) {
            return false;
        }
        return source.contains("**")
                || source.contains("~~")
                || source.contains("__")
                || source.contains("`")
                || source.matches("(?s).*\\*[^*\\n]+\\*.*")
                || source.matches("(?s).*(^|\\n)#{1,3}\\s+.*")
                || source.matches("(?s).*(^|\\n)[>\\-]\\s+.*")
                || source.matches("(?s).*(^|\\n)---(?:\\n|$).*")
                || source.matches("(?s).*\\[[^]]+]\\(https?://[^)]+\\).*");
    }

    private static Component parseLine(String line) {
        if (line.startsWith("### ")) {
            return parseInline(line.substring(4)).copy().withStyle(style -> style.withBold(true).withColor(ChatFormatting.WHITE));
        }
        if (line.startsWith("## ")) {
            return parseInline(line.substring(3)).copy().withStyle(style -> style.withBold(true).withColor(ChatFormatting.AQUA));
        }
        if (line.startsWith("# ")) {
            return parseInline(line.substring(2)).copy().withStyle(style -> style.withBold(true).withColor(ChatFormatting.GOLD));
        }
        if (line.equals("---")) {
            return Component.literal("────────────────").withStyle(ChatFormatting.DARK_GRAY);
        }
        if (line.startsWith("> ")) {
            MutableComponent quote = Component.literal("▌ ").withStyle(ChatFormatting.DARK_GRAY);
            quote.append(parseInline(line.substring(2)).copy().withStyle(style -> style.withItalic(true).withColor(ChatFormatting.GRAY)));
            return quote;
        }
        if (line.startsWith("- ")) {
            return Component.literal("• ").withStyle(ChatFormatting.GOLD).append(parseInline(line.substring(2)));
        }
        return parseInline(line);
    }

    private static MutableComponent parseInline(String text) {
        MutableComponent result = Component.empty();
        StringBuilder literal = new StringBuilder();
        int index = 0;
        while (index < text.length()) {
            if (text.charAt(index) == '\\' && index + 1 < text.length()) {
                literal.append(text.charAt(index + 1));
                index += 2;
                continue;
            }
            if (text.startsWith("**", index)) {
                int end = text.indexOf("**", index + 2);
                if (end >= 0) {
                    flush(result, literal);
                    result.append(parseInline(text.substring(index + 2, end)).withStyle(ChatFormatting.BOLD));
                    index = end + 2;
                    continue;
                }
            }
            if (text.startsWith("__", index)) {
                int end = text.indexOf("__", index + 2);
                if (end >= 0) {
                    flush(result, literal);
                    result.append(parseInline(text.substring(index + 2, end)).withStyle(ChatFormatting.UNDERLINE));
                    index = end + 2;
                    continue;
                }
            }
            if (text.startsWith("~~", index)) {
                int end = text.indexOf("~~", index + 2);
                if (end >= 0) {
                    flush(result, literal);
                    result.append(parseInline(text.substring(index + 2, end)).withStyle(ChatFormatting.STRIKETHROUGH));
                    index = end + 2;
                    continue;
                }
            }
            if (text.charAt(index) == '`') {
                int end = text.indexOf('`', index + 1);
                if (end >= 0) {
                    flush(result, literal);
                    result.append(Component.literal(text.substring(index + 1, end)).withStyle(style -> style.withColor(ChatFormatting.GREEN)));
                    index = end + 1;
                    continue;
                }
            }
            if (text.charAt(index) == '[') {
                int labelEnd = text.indexOf("](", index + 1);
                int urlEnd = labelEnd < 0 ? -1 : text.indexOf(')', labelEnd + 2);
                if (labelEnd >= 0 && urlEnd >= 0) {
                    String url = text.substring(labelEnd + 2, urlEnd);
                    if (url.startsWith("https://") || url.startsWith("http://")) {
                        flush(result, literal);
                        result.append(parseInline(text.substring(index + 1, labelEnd)).withStyle(style -> style
                                .withColor(ChatFormatting.AQUA)
                                .withUnderlined(true)
                                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url))));
                        index = urlEnd + 1;
                        continue;
                    }
                }
            }
            if (text.charAt(index) == '*') {
                int end = text.indexOf('*', index + 1);
                if (end >= 0) {
                    flush(result, literal);
                    result.append(parseInline(text.substring(index + 1, end)).withStyle(ChatFormatting.ITALIC));
                    index = end + 1;
                    continue;
                }
            }
            literal.append(text.charAt(index));
            index++;
        }
        flush(result, literal);
        return result;
    }

    private static void flush(MutableComponent target, StringBuilder literal) {
        if (!literal.isEmpty()) {
            target.append(Component.literal(literal.toString()));
            literal.setLength(0);
        }
    }
}
