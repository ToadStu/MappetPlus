package com.ToadS.mappetaddon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import javax.vecmath.Vector2d;

import mchorse.mappet.client.gui.scripts.GuiTextEditor;
import mchorse.mappet.client.gui.scripts.utils.HighlightedTextLine;
import mchorse.mappet.client.gui.scripts.utils.SyntaxStyle;
import mchorse.mappet.client.gui.utils.text.undo.TextEditUndo;
import mchorse.mappet.client.gui.utils.text.utils.Cursor;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;

/**
 * Редактор скриптов со сворачиванием блоков { ... }
 */
@SideOnly(Side.CLIENT)
public class FoldingEditor extends HintsEditor
{
    /* Дополнительное место слева под стрелки сворачивания */
    private static final int GUTTER_EXTRA = 6;

    /* Как часто пересчитывать блоки, миллисекунды */
    private static final long RESCAN_MS = 250L;

    /**
     * Строка, которая умеет прятаться (высота 0)
     */
    protected static class FoldLine extends HighlightedTextLine
    {
        public boolean hidden;
        public boolean folded;

        public FoldLine(String line)
        {
            super(line);
        }

        @Override
        public int getLines()
        {
            return this.hidden ? 0 : super.getLines();
        }
    }

    /**
     * Блок: от строки start до строки end, прячутся строки from..to
     */
    private static class Range
    {
        public final int start;
        public final int end;
        public final int from;
        public final int to;

        public Range(int start, int end, int from, int to)
        {
            this.start = start;
            this.end = end;
            this.from = from;
            this.to = to;
        }
    }

    /* Могут быть null, пока работает конструктор родителя */
    private List<Range> ranges = new ArrayList<Range>();
    private boolean anyHidden;
    private long lastScan;

    public FoldingEditor(Minecraft mc, Consumer<String> callback)
    {
        super(mc, callback);
    }

    @Override
    protected HighlightedTextLine createTextLine(String line)
    {
        return new FoldLine(line);
    }

    @Override
    public void setText(String text)
    {
        super.setText(text);

        if (this.ranges != null)
        {
            this.ranges = new ArrayList<Range>();
            this.anyHidden = false;
            this.lastScan = 0;
        }
    }

    /* ===== Вспомогательные методы ===== */

    private FoldLine foldLine(int i)
    {
        if (i < 0 || i >= this.text.size())
        {
            return null;
        }

        HighlightedTextLine line = this.text.get(i);

        return line instanceof FoldLine ? (FoldLine) line : null;
    }

    private boolean isHidden(int i)
    {
        FoldLine line = this.foldLine(i);

        return line != null && line.hidden;
    }

    private int hiddenBefore(int line)
    {
        int count = 0;

        for (int i = 0, c = Math.min(line, this.text.size()); i < c; i++)
        {
            if (this.isHidden(i))
            {
                count += 1;
            }
        }

        return count;
    }

    private int visibleCount()
    {
        int count = 0;

        for (int i = 0, c = this.text.size(); i < c; i++)
        {
            if (!this.isHidden(i))
            {
                count += 1;
            }
        }

        return count;
    }

    /**
     * Номер настоящей строки по номеру среди видимых (последняя видимая, если вышли за конец)
     */
    private int realLineFromVisual(int visual)
    {
        int count = 0;
        int last = -1;

        for (int i = 0, c = this.text.size(); i < c; i++)
        {
            if (!this.isHidden(i))
            {
                if (count == visual)
                {
                    return i;
                }

                count += 1;
                last = i;
            }
        }

        return last;
    }

    private int lineScreenY(int line)
    {
        return this.area.y + this.padding + (line - this.hiddenBefore(line)) * this.lineHeight - this.vertical.scroll;
    }

    private Range startingAt(int line)
    {
        Range best = null;

        for (Range range : this.ranges)
        {
            if (range.start == line && (best == null || range.to > best.to))
            {
                best = range;
            }
        }

        return best;
    }

    /* ===== Поиск блоков ===== */

    private List<Range> scan()
    {
        List<Range> out = new ArrayList<Range>();
        Deque<Integer> stack = new ArrayDeque<Integer>();
        boolean comment = false;

        for (int i = 0, c = this.text.size(); i < c; i++)
        {
            String s = this.text.get(i).text;
            char quote = 0;

            for (int k = 0; k < s.length(); k++)
            {
                char ch = s.charAt(k);

                if (comment)
                {
                    if (ch == '*' && k + 1 < s.length() && s.charAt(k + 1) == '/')
                    {
                        comment = false;
                        k += 1;
                    }

                    continue;
                }

                if (quote != 0)
                {
                    if (ch == '\\')
                    {
                        k += 1;
                    }
                    else if (ch == quote)
                    {
                        quote = 0;
                    }

                    continue;
                }

                if (ch == '/' && k + 1 < s.length())
                {
                    char next = s.charAt(k + 1);

                    if (next == '/')
                    {
                        break;
                    }

                    if (next == '*')
                    {
                        comment = true;
                        k += 1;

                        continue;
                    }
                }

                if (ch == '"' || ch == '\'')
                {
                    quote = ch;
                }
                else if (ch == '{')
                {
                    stack.push(i);
                }
                else if (ch == '}' && !stack.isEmpty())
                {
                    int start = stack.pop();

                    if (i > start)
                    {
                        String last = s.trim();
                        boolean pure = last.startsWith("}") && last.substring(1).replaceAll("[;,)\\s]", "").isEmpty();
                        int to = pure ? i : i - 1;
                        int from = start + 1;

                        if (to >= from)
                        {
                            out.add(new Range(start, i, from, to));
                        }
                    }
                }
            }
        }

        return out;
    }

    /**
     * Пересчитать блоки и какие строки спрятаны
     */
    public void recompute()
    {
        if (this.ranges == null)
        {
            return;
        }

        this.lastScan = System.currentTimeMillis();

        List<Range> found = this.wrapping ? new ArrayList<Range>() : this.scan();
        int size = this.text.size();
        boolean[] hide = new boolean[size];
        boolean[] starts = new boolean[size];

        for (Range range : found)
        {
            starts[range.start] = true;

            FoldLine line = this.foldLine(range.start);

            if (line != null && line.folded)
            {
                for (int k = range.from; k <= range.to && k < size; k++)
                {
                    hide[k] = true;
                }
            }
        }

        boolean changed = false;
        boolean any = false;

        for (int i = 0; i < size; i++)
        {
            FoldLine line = this.foldLine(i);

            if (line == null)
            {
                continue;
            }

            if (!starts[i])
            {
                line.folded = false;
            }

            if (line.hidden != hide[i])
            {
                line.hidden = hide[i];
                changed = true;
            }

            any |= hide[i];
        }

        this.ranges = found;
        this.anyHidden = any;

        if (changed)
        {
            this.recalculateSizes();
            this.vertical.clamp();
        }
    }

    /* ===== Сворачивание и разворачивание ===== */

    public void toggleFold(int line)
    {
        Range range = this.startingAt(line);
        FoldLine fold = this.foldLine(line);

        if (range == null || fold == null || this.wrapping)
        {
            return;
        }

        fold.folded = !fold.folded;

        if (fold.folded && this.cursor.line >= range.from && this.cursor.line <= range.to)
        {
            this.deselect();
            this.cursor.line = range.start;
            this.cursor.offset = Math.min(this.cursor.offset, this.text.get(range.start).text.length());
        }

        this.recompute();
    }

    private boolean foldAtCursor(boolean fold)
    {
        int line = this.cursor.line;
        Range best = null;

        for (Range range : this.ranges)
        {
            FoldLine start = this.foldLine(range.start);

            if (start == null || start.folded == fold || line < range.start || line > range.end)
            {
                continue;
            }

            if (fold)
            {
                /* самый вложенный блок */
                if (best == null || range.start > best.start || (range.start == best.start && range.end < best.end))
                {
                    best = range;
                }
            }
            else
            {
                /* блок, который начинается на этой строке, иначе самый вложенный */
                boolean better = best == null
                    || (range.start == line && best.start != line)
                    || (best.start != line && range.start > best.start);

                if (better)
                {
                    best = range;
                }
            }
        }

        if (best == null)
        {
            return false;
        }

        this.toggleFold(best.start);

        return true;
    }

    private void setAllFolded(boolean fold)
    {
        for (Range range : this.ranges)
        {
            FoldLine line = this.foldLine(range.start);

            if (line != null)
            {
                line.folded = fold;
            }
        }

        this.recompute();

        /* курсор не должен остаться внутри спрятанного */
        if (this.hasLine(this.cursor.line) && this.isHidden(this.cursor.line))
        {
            int line = this.cursor.line;
            Range outer = null;

            for (Range range : this.ranges)
            {
                if (range.from <= line && line <= range.to && (outer == null || range.start < outer.start))
                {
                    outer = range;
                }
            }

            if (outer != null)
            {
                this.deselect();
                this.cursor.line = outer.start;
                this.cursor.offset = Math.min(this.cursor.offset, this.text.get(outer.start).text.length());
            }
        }
    }

    private void unfoldContaining(int line)
    {
        for (Range range : this.ranges)
        {
            if (range.from <= line && line <= range.to)
            {
                FoldLine start = this.foldLine(range.start);

                if (start != null)
                {
                    start.folded = false;
                }
            }
        }

        this.recompute();
    }

    /**
     * Курсор не должен стоять в спрятанной строке
     */
    private void fixCursor(int key)
    {
        if (!this.anyHidden || this.isSelected() || !this.hasLine(this.cursor.line) || !this.isHidden(this.cursor.line))
        {
            return;
        }

        if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN)
        {
            int step = key == Keyboard.KEY_DOWN ? 1 : -1;
            int line = this.cursor.line;

            while (this.hasLine(line) && this.isHidden(line))
            {
                line += step;
            }

            if (!this.hasLine(line))
            {
                line = this.cursor.line;

                while (this.hasLine(line) && this.isHidden(line))
                {
                    line -= step;
                }
            }

            if (this.hasLine(line))
            {
                this.cursor.line = line;
                this.cursor.offset = Math.min(this.cursor.offset, this.text.get(line).text.length());

                return;
            }
        }

        this.unfoldContaining(this.cursor.line);
    }

    /* ===== Раскладка ===== */

    @Override
    protected int getShiftX()
    {
        int shift = super.getShiftX();

        return shift > 0 ? shift + GUTTER_EXTRA : 0;
    }

    @Override
    protected Vector2d getCursorPosition(Cursor cursor)
    {
        Vector2d pos = super.getCursorPosition(cursor);

        if (!this.wrapping && this.anyHidden)
        {
            pos.y -= this.hiddenBefore(cursor.line) * this.lineHeight;
        }

        return pos;
    }

    @Override
    public void moveCursorTo(Cursor cursor, int x, int y)
    {
        if (!this.wrapping && this.anyHidden)
        {
            int relative = y - (this.area.y + this.padding) + this.vertical.scroll;
            int visual = relative < 0 ? 0 : relative / this.lineHeight;
            int real = this.realLineFromVisual(visual);

            if (real >= 0)
            {
                y += (real - visual) * this.lineHeight;
            }
        }

        super.moveCursorTo(cursor, x, y);
    }

    /* ===== Ввод ===== */

    @Override
    protected boolean handleKeys(GuiContext context, TextEditUndo undo, boolean ctrl, boolean shift)
    {
        int key = context.keyCode;

        if (ctrl && shift && !this.wrapping)
        {
            if (key == Keyboard.KEY_LBRACKET)
            {
                this.foldAtCursor(true);

                return true;
            }
            else if (key == Keyboard.KEY_RBRACKET)
            {
                this.foldAtCursor(false);

                return true;
            }
            else if (key == Keyboard.KEY_MINUS)
            {
                this.setAllFolded(true);

                return true;
            }
            else if (key == Keyboard.KEY_EQUALS)
            {
                this.setAllFolded(false);

                return true;
            }
        }

        boolean result = super.handleKeys(context, undo, ctrl, shift);

        this.recompute();
        this.fixCursor(key);

        return result;
    }

    @Override
    public boolean mouseClicked(GuiContext context)
    {
        if (!this.wrapping && this.ranges != null && context.mouseButton == 0 && this.area.isInside(context))
        {
            int shift = this.getShiftX();

            if (shift > 0 && context.mouseX >= this.area.x + shift - 14 && context.mouseX < this.area.x + shift)
            {
                int relative = context.mouseY - (this.area.y + this.padding) + this.vertical.scroll;

                if (relative >= 0 && relative / this.lineHeight < this.visibleCount())
                {
                    int real = this.realLineFromVisual(relative / this.lineHeight);

                    if (real >= 0 && this.startingAt(real) != null)
                    {
                        this.toggleFold(real);

                        return true;
                    }
                }
            }
        }

        return super.mouseClicked(context);
    }

    /* ===== Отрисовка ===== */

    @Override
    public void draw(GuiContext context)
    {
        if (this.ranges != null && System.currentTimeMillis() - this.lastScan > RESCAN_MS)
        {
            this.recompute();
        }

        super.draw(context);
    }

    @Override
    protected void drawTextLine(String line, int i, int j, int nx, int ny)
    {
        if (this.isHidden(i))
        {
            return;
        }

        super.drawTextLine(line, i, j, nx, ny);

        if (j != 0 || this.wrapping || this.ranges == null)
        {
            return;
        }

        FoldLine fold = this.foldLine(i);
        Range range = this.startingAt(i);

        if (fold == null || !fold.folded || range == null)
        {
            return;
        }

        SyntaxStyle style = this.getHighlighter().getStyle();
        String dots = "...";
        int x = nx + this.font.getStringWidth(line) + this.lineExtraWidth(i) + 5;
        int w = this.font.getStringWidth(dots) + 6;

        Gui.drawRect(x, ny - 1, x + w, ny + this.font.FONT_HEIGHT + 1, 0x44ffffff);
        this.font.drawString(dots, x + 3, ny, 0xff000000 | style.comments, style.shadow);

        /* закрывающая скобка, если её строка спрятана */
        if (range.to == range.end)
        {
            this.font.drawString(this.text.get(range.end).text.trim(), x + w + 4, ny, 0xff000000 | style.other, style.shadow);
        }
    }

    private void drawArrow(int mx, int my, boolean collapsed, int color)
    {
        for (int k = 0; k < 3; k++)
        {
            if (collapsed)
            {
                Gui.drawRect(mx - 2 + k, my - 2 + k, mx - 1 + k, my + 3 - k, color);
            }
            else
            {
                Gui.drawRect(mx - 2 + k, my - 2 + k, mx + 3 - k, my - 1 + k, color);
            }
        }
    }

    @Override
    protected void drawForeground(GuiContext context)
    {
        super.drawForeground(context);

        int shift = this.getShiftX();

        if (this.wrapping || this.ranges == null || this.ranges.isEmpty() || shift <= 0)
        {
            return;
        }

        SyntaxStyle style = this.getHighlighter().getStyle();
        boolean gutter = context.mouseX >= this.area.x && context.mouseX < this.area.x + shift && this.area.isInside(context);
        int normal = 0xff000000 | style.lineNumbers;
        int bright = 0xff000000 | style.other;
        Set<Integer> seen = new HashSet<Integer>();

        for (Range range : this.ranges)
        {
            FoldLine fold = this.foldLine(range.start);

            if (fold == null || fold.hidden || !seen.add(range.start))
            {
                continue;
            }

            int y = this.lineScreenY(range.start);

            if (y + this.lineHeight < this.area.y || y > this.area.ey())
            {
                continue;
            }

            if (fold.folded || gutter)
            {
                boolean hover = gutter && context.mouseY >= y && context.mouseY < y + this.lineHeight;

                this.drawArrow(this.area.x + shift - 6, y + this.font.FONT_HEIGHT / 2, fold.folded, hover ? bright : normal);
            }
        }
    }
}