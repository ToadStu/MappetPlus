package com.ToadS.mappetaddon;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import javax.vecmath.Vector2d;

import mchorse.mappet.client.gui.scripts.GuiDocumentationOverlayPanel;
import mchorse.mappet.client.gui.scripts.GuiTextEditor;
import mchorse.mappet.client.gui.scripts.utils.HighlightedTextLine;
import mchorse.mappet.client.gui.scripts.utils.SyntaxStyle;
import mchorse.mappet.client.gui.scripts.utils.TextSegment;
import mchorse.mappet.client.gui.scripts.utils.documentation.DocClass;
import mchorse.mappet.client.gui.scripts.utils.documentation.DocMethod;
import mchorse.mappet.client.gui.utils.text.undo.TextEditUndo;
import mchorse.mappet.client.gui.utils.text.utils.Cursor;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Редактор скриптов с подсказками имён параметров перед аргументами вызовов
 */
@SideOnly(Side.CLIENT)
public class HintsEditor extends GuiTextEditor
{
    /* Как часто пересчитывать подсказки, миллисекунды */
    private static final long RESCAN_MS = 250L;

    /* ===== Анимация появления подсказок (можно менять) ===== */

    /* Длительность, миллисекунды */
    private static final long ANIM_MS = 260L;

    /* Начальная непрозрачность (0 - невидимая, 1 - полностью видимая) */
    private static final float START_ALPHA = 0.25F;

    /* Если редактор не рисовался дольше этого времени, анимация проигрывается заново */
    private static final long REOPEN_MS = 400L;

    /* Слова, после которых скобка - не вызов метода */
    private static final Set<String> NOT_CALLS = new HashSet<String>(Arrays.asList(
        "if", "for", "while", "switch", "catch", "function", "return", "typeof", "with"));

    /* Кэш документации: имя метода -> список вариантов (имена параметров) */
    private static final Map<String, List<List<String>>> DOC_CACHE = new HashMap<String, List<List<String>>>();
    private static final Map<String, Long> DOC_MISS = new HashMap<String, Long>();

    private static class Hint
    {
        public final int offset;
        public final String text;
        public final int advance;

        public Hint(int offset, String text, int advance)
        {
            this.offset = offset;
            this.text = text;
            this.advance = advance;
        }
    }

    private static class LineHints
    {
        public final List<Hint> list = new ArrayList<Hint>();

        /* Полная ширина всех подсказок строки (без учёта анимации) */
        public int total;

        public void finish()
        {
            Collections.sort(this.list, new Comparator<Hint>()
            {
                @Override
                public int compare(Hint a, Hint b)
                {
                    return Integer.compare(a.offset, b.offset);
                }
            });

            this.total = 0;

            for (Hint hint : this.list)
            {
                this.total += hint.advance;
            }
        }
    }

    private static class Frame
    {
        public final char open;
        public final boolean call;
        public final String name;
        public boolean needStart;
        public final List<int[]> starts = new ArrayList<int[]>();

        public Frame(char open, String name)
        {
            this.open = open;
            this.name = name;
            this.call = name != null;
            this.needStart = this.call;
        }
    }

    /* Могут быть null, пока работает конструктор родителя */
    private Map<Integer, LineHints> byLine = new HashMap<Integer, LineHints>();
    private int maxExtra;
    private long lastScan;

    /* Когда появилась каждая подсказка: объект строки -> ("номер:текст" -> время) */
    private final Map<Object, Map<String, Long>> births = new IdentityHashMap<Object, Map<String, Long>>();
    private long lastDraw;

    /* Время текущего кадра: по нему считается ширина подсказок, чтобы всё в кадре совпадало */
    private long frameTime;

    public HintsEditor(Minecraft mc, Consumer<String> callback)
    {
        super(mc, callback);
    }

    /* ===== Настройки ===== */

    private static boolean hintsEnabled()
    {
        return ModConfig.enableHints == null || ModConfig.enableHints.get();
    }

    private static boolean hintsAnimated()
    {
        return ModConfig.animateHints == null || ModConfig.animateHints.get();
    }

    private static int hintsTextColor()
    {
        return (ModConfig.hintsTextColor == null ? 0x90918B : ModConfig.hintsTextColor.get()) & 0xFFFFFF;
    }

    private static int hintsBackgroundColor()
    {
        return (ModConfig.hintsBackgroundColor == null ? 0xFFFFFF : ModConfig.hintsBackgroundColor.get()) & 0xFFFFFF;
    }

    private static int hintsBackgroundOpacity()
    {
        int value = ModConfig.hintsBackgroundOpacity == null ? 20 : ModConfig.hintsBackgroundOpacity.get();

        return Math.max(0, Math.min(100, value));
    }

    /* ===== Документация ===== */

    private static String readString(Object object, String name)
    {
        for (Class<?> clazz = object.getClass(); clazz != null && clazz != Object.class; clazz = clazz.getSuperclass())
        {
            try
            {
                Field field = clazz.getDeclaredField(name);

                field.setAccessible(true);

                Object value = field.get(object);

                return value instanceof String ? (String) value : null;
            }
            catch (Throwable e)
            {}
        }

        return null;
    }

    private static List<String> argumentNames(DocMethod method)
    {
        try
        {
            Field field = DocMethod.class.getField("arguments");
            Object value = field.get(method);

            if (!(value instanceof List))
            {
                return null;
            }

            List<String> names = new ArrayList<String>();

            for (Object argument : (List<?>) value)
            {
                String name = argument == null ? null : readString(argument, "name");

                if (name == null || name.isEmpty())
                {
                    return null;
                }

                names.add(name);
            }

            return names;
        }
        catch (Throwable e)
        {
            return null;
        }
    }

    private static List<List<String>> loadOverloads(String name)
    {
        List<List<String>> out = new ArrayList<List<String>>();

        try
        {
            List<DocClass> classes = GuiDocumentationOverlayPanel.search(name);

            for (DocClass docClass : classes)
            {
                for (DocMethod method : docClass.methods)
                {
                    if (!name.equals(readString(method, "name")))
                    {
                        continue;
                    }

                    List<String> names = argumentNames(method);

                    if (names != null && !out.contains(names))
                    {
                        out.add(names);
                    }
                }
            }
        }
        catch (Throwable e)
        {}

        return out;
    }

    private static synchronized List<String> paramNames(String name, int argc)
    {
        List<List<String>> overloads = DOC_CACHE.get(name);

        if (overloads == null)
        {
            long now = System.currentTimeMillis();
            Long miss = DOC_MISS.get(name);

            if (miss != null && now - miss < 5000L)
            {
                return null;
            }

            overloads = loadOverloads(name);

            if (overloads.isEmpty())
            {
                DOC_MISS.put(name, now);

                return null;
            }

            DOC_CACHE.put(name, overloads);
        }

        for (List<String> names : overloads)
        {
            if (names.size() == argc)
            {
                return names;
            }
        }

        return null;
    }

    /* ===== Разбор вызовов ===== */

    /**
     * Имя метода перед скобкой в позиции k или null, если это не вызов
     */
    private static String calleeName(String s, int k)
    {
        int p = k - 1;

        while (p >= 0 && s.charAt(p) == ' ')
        {
            p -= 1;
        }

        int end = p + 1;

        while (p >= 0 && Character.isJavaIdentifierPart(s.charAt(p)))
        {
            p -= 1;
        }

        String name = s.substring(p + 1, end);

        if (name.isEmpty() || !Character.isJavaIdentifierStart(name.charAt(0)) || NOT_CALLS.contains(name))
        {
            return null;
        }

        /* объявление функции: function name( */
        if (s.substring(0, p + 1).trim().endsWith("function"))
        {
            return null;
        }

        return name;
    }

    private void finishCall(Frame frame, Map<Integer, LineHints> out)
    {
        int argc = frame.starts.size();

        if (argc == 0)
        {
            return;
        }

        List<String> names = paramNames(frame.name, argc);

        if (names == null)
        {
            return;
        }

        for (int a = 0; a < argc && a < names.size(); a++)
        {
            int[] pos = frame.starts.get(a);
            String label = names.get(a) + ":";
            LineHints hints = out.get(pos[0]);

            if (hints == null)
            {
                hints = new LineHints();
                out.put(pos[0], hints);
            }

            hints.list.add(new Hint(pos[1], label, this.font.getStringWidth(label) + 10));
        }
    }

    private Map<Integer, LineHints> parseCalls()
    {
        Map<Integer, LineHints> out = new HashMap<Integer, LineHints>();
        Deque<Frame> stack = new ArrayDeque<Frame>();
        boolean comment = false;

        for (int i = 0, c = this.text.size(); i < c; i++)
        {
            String s = this.text.get(i).text;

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

                if (Character.isWhitespace(ch))
                {
                    continue;
                }

                Frame top = stack.peek();

                /* первый символ аргумента */
                if (top != null && top.call && top.needStart && ch != ')' && ch != ',')
                {
                    top.starts.add(new int[] {i, k});
                    top.needStart = false;
                }

                if (ch == '"' || ch == '\'')
                {
                    char quote = ch;

                    k += 1;

                    while (k < s.length())
                    {
                        char d = s.charAt(k);

                        if (d == '\\')
                        {
                            k += 1;
                        }
                        else if (d == quote)
                        {
                            break;
                        }

                        k += 1;
                    }
                }
                else if (ch == '(')
                {
                    stack.push(new Frame('(', calleeName(s, k)));
                }
                else if (ch == '[' || ch == '{')
                {
                    stack.push(new Frame(ch, null));
                }
                else if (ch == ',')
                {
                    if (top != null && top.call)
                    {
                        top.needStart = true;
                    }
                }
                else if (ch == ')')
                {
                    while (!stack.isEmpty())
                    {
                        Frame frame = stack.pop();

                        if (frame.open == '(')
                        {
                            if (frame.call)
                            {
                                this.finishCall(frame, out);
                            }

                            break;
                        }
                    }
                }
                else if (ch == ']' || ch == '}')
                {
                    char open = ch == ']' ? '[' : '{';

                    while (!stack.isEmpty())
                    {
                        if (stack.pop().open == open)
                        {
                            break;
                        }
                    }
                }
            }
        }

        for (LineHints hints : out.values())
        {
            hints.finish();
        }

        return out;
    }

    /**
     * Пересчитать подсказки по всему тексту
     */
    public void rescanHints()
    {
        if (this.byLine == null)
        {
            return;
        }

        this.lastScan = System.currentTimeMillis();
        this.byLine = this.wrapping || !hintsEnabled() ? new HashMap<Integer, LineHints>() : this.parseCalls();

        int max = 0;

        for (LineHints hints : this.byLine.values())
        {
            max = Math.max(max, hints.total);
        }

        if (max != this.maxExtra)
        {
            this.maxExtra = max;
            this.recalculateSizes();
        }

        this.pruneBirths();
    }

    /**
     * Забыть время появления у подсказок и строк, которых больше нет
     */
    private void pruneBirths()
    {
        if (this.births.isEmpty())
        {
            return;
        }

        Set<Object> alive = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());

        for (int i = 0, c = this.text.size(); i < c; i++)
        {
            HighlightedTextLine line = this.text.get(i);
            Map<String, Long> born = this.births.get(line);

            alive.add(line);

            if (born == null)
            {
                continue;
            }

            LineHints hints = this.byLine.get(i);
            Set<String> keys = new HashSet<String>();

            if (hints != null)
            {
                for (int n = 0; n < hints.list.size(); n++)
                {
                    keys.add(n + ":" + hints.list.get(n).text);
                }
            }

            born.keySet().retainAll(keys);
        }

        this.births.keySet().retainAll(alive);
    }

    /* ===== Анимированная ширина подсказок ===== */

    /**
     * Плавность от 0 до 1 для подсказки, которая появилась в момент start
     */
    private float eased(long now, long start)
    {
        float progress = Math.max(0F, Math.min(1F, (now - start) / (float) ANIM_MS));
        float rest = 1F - progress;

        return 1F - rest * rest * rest;
    }

    /**
     * Сколько места подсказка занимает сейчас (во время появления растёт от 0 до полной ширины)
     */
    private int advanceOf(int lineIndex, int ordinal, Hint hint)
    {
        if (!hintsAnimated() || lineIndex < 0 || lineIndex >= this.text.size())
        {
            return hint.advance;
        }

        Map<String, Long> born = this.births.get(this.text.get(lineIndex));

        if (born == null)
        {
            return 0;
        }

        Long start = born.get(ordinal + ":" + hint.text);

        if (start == null)
        {
            return 0;
        }

        return Math.round(hint.advance * this.eased(this.frameTime, start));
    }

    private int hintWidthUpTo(int line, int offset)
    {
        if (this.byLine == null || this.wrapping)
        {
            return 0;
        }

        LineHints hints = this.byLine.get(line);

        if (hints == null)
        {
            return 0;
        }

        int width = 0;

        for (int n = 0; n < hints.list.size(); n++)
        {
            Hint hint = hints.list.get(n);

            if (hint.offset <= offset)
            {
                width += this.advanceOf(line, n, hint);
            }
        }

        return width;
    }

    /**
     * Ширина начала строки до символа offset вместе с подсказками
     */
    protected int textWidthTo(int lineIndex, String line, int offset)
    {
        return this.font.getStringWidth(line.substring(0, Math.min(offset, line.length()))) + this.hintWidthUpTo(lineIndex, offset);
    }

    /**
     * Сколько пикселей занимают все подсказки строки сейчас
     */
    protected int lineExtraWidth(int lineIndex)
    {
        if (this.byLine == null || this.wrapping)
        {
            return 0;
        }

        LineHints hints = this.byLine.get(lineIndex);

        if (hints == null)
        {
            return 0;
        }

        int width = 0;

        for (int n = 0; n < hints.list.size(); n++)
        {
            width += this.advanceOf(lineIndex, n, hints.list.get(n));
        }

        return width;
    }

    @Override
    protected void recalculateSizes()
    {
        super.recalculateSizes();

        /* для прокрутки берём полную ширину, чтобы она не прыгала во время анимации */
        if (this.byLine != null && !this.wrapping)
        {
            this.horizontal.scrollSize += this.maxExtra;
        }
    }

    @Override
    protected Vector2d getCursorPosition(Cursor cursor)
    {
        Vector2d pos = super.getCursorPosition(cursor);

        if (!this.wrapping && this.byLine != null && this.hasLine(cursor.line))
        {
            pos.x += this.hintWidthUpTo(cursor.line, cursor.offset);
        }

        return pos;
    }

    @Override
    public void moveCursorTo(Cursor cursor, int x, int y)
    {
        super.moveCursorTo(cursor, x, y);

        if (this.wrapping || this.byLine == null || !this.hasLine(cursor.line))
        {
            return;
        }

        LineHints hints = this.byLine.get(cursor.line);

        if (hints == null || hints.list.isEmpty())
        {
            return;
        }

        int[] advances = new int[hints.list.size()];

        for (int n = 0; n < advances.length; n++)
        {
            advances[n] = this.advanceOf(cursor.line, n, hints.list.get(n));
        }

        int content = x - (this.area.x + this.padding) + this.horizontal.scroll - this.getShiftX();
        String line = this.text.get(cursor.line).text;
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;

        for (int k = 0; k <= line.length(); k++)
        {
            int extra = 0;

            for (int n = 0; n < advances.length; n++)
            {
                if (hints.list.get(n).offset <= k)
                {
                    extra += advances[n];
                }
            }

            int width = this.font.getStringWidth(line.substring(0, k)) + extra;
            int distance = Math.abs(width - content);

            if (distance < bestDistance)
            {
                bestDistance = distance;
                best = k;
            }
            else if (width > content)
            {
                break;
            }
        }

        cursor.offset = best;
    }

    /* ===== Ввод и отрисовка ===== */

    @Override
    protected boolean handleKeys(GuiContext context, TextEditUndo undo, boolean ctrl, boolean shift)
    {
        boolean result = super.handleKeys(context, undo, ctrl, shift);

        this.rescanHints();

        return result;
    }

    @Override
    public void setText(String text)
    {
        super.setText(text);

        if (this.byLine != null)
        {
            this.byLine = new HashMap<Integer, LineHints>();
            this.maxExtra = 0;
            this.lastScan = 0;
            this.births.clear();
        }
    }

    @Override
    public void draw(GuiContext context)
    {
        long now = System.currentTimeMillis();

        if (this.byLine != null)
        {
            /* Вернулись в редактор после другой панели: анимация проигрывается заново */
            if (this.lastDraw != 0 && now - this.lastDraw > REOPEN_MS)
            {
                this.births.clear();
            }

            this.lastDraw = now;
            this.frameTime = now;

            if (now - this.lastScan > RESCAN_MS)
            {
                this.rescanHints();
            }

            /* У свёрнутых (спрятанных) строк забываем возраст подсказок,
             * чтобы при разворачивании они появились с анимацией */
            if (!this.births.isEmpty())
            {
                for (int i = 0, c = this.text.size(); i < c; i++)
                {
                    HighlightedTextLine line = this.text.get(i);

                    if (line.getLines() == 0)
                    {
                        this.births.remove(line);
                    }
                }
            }
        }

        super.draw(context);
    }

    @Override
    protected void drawTextLine(String line, int i, int j, int nx, int ny)
    {
        LineHints hints = this.byLine == null || this.wrapping || j != 0 ? null : this.byLine.get(i);

        if (hints == null || hints.list.isEmpty())
        {
            super.drawTextLine(line, i, j, nx, ny);

            return;
        }

        /* Номер строки и разбор подсветки делает родитель, а сам текст он рисует далеко за экраном */
        super.drawTextLine(line, i, j, nx - 100000, ny);

        HighlightedTextLine textLine = this.text.get(i);

        if (textLine.segments == null)
        {
            return;
        }

        SyntaxStyle style = this.getHighlighter().getStyle();
        long now = this.frameTime != 0 ? this.frameTime : System.currentTimeMillis();
        boolean animate = hintsAnimated();
        int textRgb = hintsTextColor();
        int bgRgb = hintsBackgroundColor();
        int opacity = hintsBackgroundOpacity();
        Map<String, Long> born = null;

        if (animate)
        {
            born = this.births.get(textLine);

            if (born == null)
            {
                born = new HashMap<String, Long>();
                this.births.put(textLine, born);
            }
        }

        int x = nx;
        int offset = 0;
        int next = 0;

        for (TextSegment segment : textLine.segments)
        {
            String s = segment.text;
            int pos = 0;

            while (pos < s.length())
            {
                /* подсказки, которые стоят перед этим символом */
                while (next < hints.list.size() && hints.list.get(next).offset <= offset + pos)
                {
                    Hint hint = hints.list.get(next);
                    float eased = 1F;

                    if (born != null)
                    {
                        String key = next + ":" + hint.text;
                        Long start = born.get(key);

                        if (start == null)
                        {
                            start = now;
                            born.put(key, start);
                        }

                        eased = this.eased(now, start);
                    }

                    /* место под подсказку растёт, и код справа едет вправо */
                    int advance = born == null ? hint.advance : Math.round(hint.advance * eased);
                    float factor = born == null ? 1F : START_ALPHA + (1F - START_ALPHA) * eased;

                    /* плашка прижата правым краем к растущему месту: выезжает слева */
                    int boxRight = x + advance - 3;
                    int boxLeft = boxRight - (hint.advance - 4);
                    int clipLeft = Math.max(boxLeft, x);
                    int bgAlpha = Math.round(255F * opacity / 100F * factor);
                    int textAlpha = Math.round(255F * factor);

                    if (bgAlpha > 0 && boxRight > clipLeft)
                    {
                        Gui.drawRect(clipLeft, ny - 1, boxRight, ny + this.font.FONT_HEIGHT + 1, (bgAlpha << 24) | bgRgb);
                    }

                    /* при очень малой прозрачности шрифт рисует текст непрозрачным */
                    if (textAlpha >= 8)
                    {
                        int color = (textAlpha << 24) | textRgb;

                        if (boxLeft >= x)
                        {
                            this.font.drawString(hint.text, boxLeft + 3, ny, color, false);
                        }
                        else
                        {
                            /* часть надписи ещё "под" предыдущим кодом: рисуем только те символы, что уже вышли */
                            int tx = boxLeft + 3;

                            for (int c = 0; c < hint.text.length(); c++)
                            {
                                char ch = hint.text.charAt(c);

                                if (tx >= x)
                                {
                                    this.font.drawString(String.valueOf(ch), tx, ny, color, false);
                                }

                                tx += this.font.getCharWidth(ch);
                            }
                        }
                    }

                    x += advance;
                    next += 1;
                }

                int end = s.length();

                if (next < hints.list.size())
                {
                    int cut = hints.list.get(next).offset - offset;

                    if (cut > pos && cut < end)
                    {
                        end = cut;
                    }
                }

                String piece = s.substring(pos, end);

                this.font.drawString(piece, x, ny, segment.color, style.shadow);

                x += this.font.getStringWidth(piece);
                pos = end;
            }

            offset += s.length();
        }
    }
}