package com.notbrick.blissgems;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/** Turns section-sign codes into styled components, like the plugin's action bar code. */
final class Text {
    private static final int[] COLORS = {
        0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    /** textFont applies to plain ASCII only, so icon glyphs stay in the default font. May be null. */
    static MutableComponent legacy(String legacy, FontDescription textFont) {
        MutableComponent out = Component.empty();
        StringBuilder run = new StringBuilder();
        Style style = Style.EMPTY;
        boolean glyphRun = false;
        for (int i = 0; i < legacy.length(); i++) {
            char ch = legacy.charAt(i);
            if (ch == '\u00a7' && i + 1 < legacy.length()) {
                flush(out, run, style, glyphRun ? null : textFont);
                char code = Character.toLowerCase(legacy.charAt(++i));
                int color = "0123456789abcdef".indexOf(code);
                if (color >= 0) {
                    style = Style.EMPTY.withColor(COLORS[color]);
                } else {
                    style = switch (code) {
                        case 'l' -> style.withBold(true);
                        case 'o' -> style.withItalic(true);
                        case 'm' -> style.withStrikethrough(true);
                        case 'n' -> style.withUnderlined(true);
                        case 'k' -> style.withObfuscated(true);
                        case 'r' -> Style.EMPTY;
                        default -> style;
                    };
                }
                continue;
            }
            boolean glyph = ch < ' ' || ch > '~';
            if (glyph != glyphRun) {
                flush(out, run, style, glyphRun ? null : textFont);
                glyphRun = glyph;
            }
            run.append(ch);
        }
        flush(out, run, style, glyphRun ? null : textFont);
        return out;
    }

    private static void flush(MutableComponent out, StringBuilder run, Style style, FontDescription font) {
        if (run.isEmpty()) {
            return;
        }
        out.append(Component.literal(run.toString()).withStyle(font != null ? style.withFont(font) : style));
        run.setLength(0);
    }
}
