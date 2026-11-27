package com.ToadS.mappetaddon;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.vecmath.Vector2d;

import mchorse.mappet.api.scripts.user.data.ScriptVector;
import mchorse.mappet.api.scripts.user.entities.IScriptEntity;
import mchorse.mappet.api.scripts.user.entities.IScriptPlayer;
import mchorse.mappet.api.scripts.user.items.IScriptInventory;
import mchorse.mappet.api.scripts.user.items.IScriptItemStack;
import mchorse.mappet.api.scripts.user.mappet.IMappetQuests;
import mchorse.mappet.api.scripts.user.mappet.IMappetUIBuilder;
import mchorse.mappet.api.scripts.user.mappet.IMappetUIContext;
import mchorse.mappet.api.scripts.user.nbt.INBT;
import mchorse.mappet.api.scripts.user.nbt.INBTCompound;
import mchorse.mappet.client.gui.scripts.GuiTextEditor;
import mchorse.mappet.client.gui.scripts.utils.SyntaxStyle;
import mchorse.mappet.client.gui.utils.text.undo.TextEditUndo;
import mchorse.mclib.McLib;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import mchorse.mclib.client.gui.framework.elements.utils.GuiDraw;
import mchorse.mclib.utils.ColorUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import com.ToadS.mappetaddon.ModConfig;

@SideOnly(Side.CLIENT)
public class AutocompleteEditor extends FoldingEditor
{
    /* ===== Настройки анимаций (можно менять) ===== */

    /* Скорость движения полоски курсора: больше - быстрее */
    private static final float CARET_SPEED = 28F;

    /* Скорость растягивания и перемещения выделения */
    private static final float SELECTION_SPEED = 22F;

    /* Скорость скольжения подсветки в списке подсказок */
    private static final float POPUP_SPEED = 22F;

    /* Время появления набранных символов, миллисекунды (0 - выключить) */
    private static final long FADE_MS = 30L;

    /* Показывать глобальные имена с типами (world : IScriptWorld и т.п.) */
    private static final boolean SHOW_TYPE_GLOBALS = true;

    /* ===== Внешний вид списка ===== */

    private static final int ROW = 14;
    private static final int MAX_ROWS = 8;
    private static final int TEXT_X = 20;

    /* Виды вставки: что добавлять после имени */
    private static final int PLAIN = 0;
    private static final int CALL_EMPTY = 1;
    private static final int CALL_ARGS = 2;

    /* Виды иконок */
    private static final int IC_METHOD = 0;
    private static final int IC_VAR = 1;
    private static final int IC_PARAM = 2;
    private static final int IC_FUNC = 3;
    private static final int IC_GLOBAL = 4;
    private static final int IC_KEYWORD = 5;

    /* Запасной список, если чтение jar не сработает */
    private static final Class<?>[] FALLBACK = {
        IScriptEntity.class, IScriptPlayer.class, ScriptVector.class,
        IScriptInventory.class, IScriptItemStack.class, IMappetQuests.class,
        IMappetUIBuilder.class, IMappetUIContext.class, INBT.class, INBTCompound.class
    };

    private static final String[] KEYWORDS = {
        "function", "var", "let", "const", "return", "if", "else", "for", "while",
        "switch", "case", "break", "continue", "true", "false", "null", "new",
        "try", "catch", "typeof"
    };

    /* Стандартные глобальные имена JavaScript (Nashorn) */
    private static final String[] GLOBALS = {
        "Math", "JSON", "Java", "Object", "Array", "String", "Number", "Date",
        "parseInt", "parseFloat", "isNaN", "print"
    };

    /* Имена с типами, как на скриншотах. Показываются, только если интерфейс есть в jar */
    private static final String[][] TYPE_GLOBALS = {
        {"blockState", "IScriptBlockState"}, {"entity", "IScriptEntity"},
        {"entityItem", "IScriptEntityItem"}, {"event", "IScriptEvent"},
        {"inventory", "IScriptInventory"}, {"item", "IScriptItem"},
        {"itemStack", "IScriptItemStack"}, {"mappet", "IScriptFactory"},
        {"npc", "IScriptNpc"}, {"player", "IScriptPlayer"},
        {"rayTrace", "IScriptRayTrace"}, {"server", "IScriptServer"},
        {"tileEntity", "IScriptTileEntity"}, {"world", "IScriptWorld"}
    };

    /* Поиск объявлений в тексте скрипта */
    private static final Pattern DECL = Pattern.compile("\\b(?:var|let|const)\\s+([A-Za-z_$][\\w$]*)(?:\\s*=\\s*([^;\\n]*))?");
    private static final Pattern FUNC = Pattern.compile("\\bfunction\\s*([A-Za-z_$][\\w$]*)?\\s*\\(([^)]*)\\)");
    private static final Pattern ARROW = Pattern.compile("\\(([^()]*)\\)\\s*=>|([A-Za-z_$][\\w$]*)\\s*=>");
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][\\w$]*");
    private static final Pattern CALL = Pattern.compile("\\.([A-Za-z_$][\\w$]*+)\\s*\\(");
    private static final Pattern PROP = Pattern.compile("\\.([A-Za-z_$][\\w$]*+)(?!\\s*\\()");

    /* ===== Данные о методах API ===== */

    private static class MethodInfo
    {
        public String params;
        public String ret;
        public int overloads;
        public boolean hasArgs;
    }

    /* имя метода -> информация */
    private static Map<String, MethodInfo> methods;

    /* имя метода -> тип, который он возвращает */
    private static final Map<String, String> RETURNS = new HashMap<String, String>();

    /* простые имена всех классов скриптового API */
    private static final Set<String> CLASS_NAMES = new HashSet<String>();

    /* ===== Список подсказок ===== */

    private static class Item
    {
        public final String display;
        public final String type;
        public final String extra;
        public final int icon;
        public final int insertKind;
        public final String insert;

        public Item(String display, String type, String extra, int icon, int insertKind, String insert)
        {
            this.display = display;
            this.type = type;
            this.extra = extra;
            this.icon = icon;
            this.insertKind = insertKind;
            this.insert = insert;
        }
    }

    private static class Ident
    {
        public final String name;
        public final int icon;
        public final String type;

        public Ident(String name, int icon, String type)
        {
            this.name = name;
            this.icon = icon;
            this.type = type;
        }
    }

    private final List<Item> items = new ArrayList<Item>();
    private int contentWidth;
    private String prefix = "";
    private int selected;
    private int scroll;

    /* Список открыт на пустом слове (Enter тогда не вставляет) */
    private boolean soft;

    /* Список вызван вручную (Ctrl+Пробел) */
    private boolean force;

    /* Положение списка на экране (для мыши) */
    private boolean popVisible;
    private int popX;
    private int popY;
    private int popW;
    private int popH;

    /* Позиция подсветки в списке (в пикселях от верха списка) */
    private float popHighlight = Float.NaN;

    /* ===== Анимации редактора ===== */

    private static class Fade
    {
        public int line;
        public int start;
        public int end;
        public long time;

        public Fade(int line, int start, int end, long time)
        {
            this.line = line;
            this.start = start;
            this.end = end;
            this.time = time;
        }
    }

    /* Может быть null, пока вызывается конструктор родителя */
    private List<Fade> fades = new ArrayList<Fade>();

    private GuiContext drawContext;
    private long lastNanos = System.nanoTime();
    private float frameDt;

    /* Нарисованы ли наши курсор и выделение вместо оригинальных */
    private boolean overlay;

    /* Положение курсора в координатах содержимого */
    private float caretX = Float.NaN;
    private float caretY;
    private boolean caretMoving;

    /* Положение выделения в координатах содержимого */
    private boolean hadSelection;
    private boolean selVisible;
    private float selMinX;
    private float selMinY;
    private float selMaxX;
    private float selMaxY;

    public AutocompleteEditor(Minecraft mc)
    {
        super(mc, null);

        /* наши курсор и выделение рисуются в drawBackground() */
        this.background();
    }

    private static void log(String message)
    {
        System.out.println("[MappetAddon] " + message);
    }

    private static float ease(float dt, float speed)
    {
        return 1F - (float) Math.exp(-speed * dt);
    }

    /* ===== Чтение API из jar ===== */

    /**
     * Читает методы из байткода классов, не загружая сами классы.
     * Записывает "параметры|тип результата"
     */
    private static class Collector extends ClassVisitor
    {
        private final Map<String, Set<String>> signatures;
        private boolean accessible;

        public Collector(Map<String, Set<String>> signatures)
        {
            super(Opcodes.ASM5);

            this.signatures = signatures;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces)
        {
            this.accessible = (access & Opcodes.ACC_PUBLIC) != 0;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions)
        {
            if (!this.accessible
                || (access & Opcodes.ACC_PUBLIC) == 0
                || (access & Opcodes.ACC_SYNTHETIC) != 0
                || (access & Opcodes.ACC_BRIDGE) != 0
                || name.startsWith("<"))
            {
                return null;
            }

            StringBuilder args = new StringBuilder();
            Type[] types = Type.getArgumentTypes(desc);

            for (int i = 0; i < types.length; i++)
            {
                args.append(i > 0 ? ", " : "").append(simple(types[i].getClassName()));
            }

            String ret = simple(Type.getReturnType(desc).getClassName());

            Set<String> set = this.signatures.get(name);

            if (set == null)
            {
                set = new TreeSet<String>();
                this.signatures.put(name, set);
            }

            set.add(args + "|" + ret);

            return null;
        }
    }

    private static String simple(String className)
    {
        return className.substring(className.lastIndexOf('.') + 1);
    }

    private static void scanJar(Map<String, Set<String>> signatures)
    {
        String root = "mchorse/mappet/api/scripts/";
        int classes = 0;
        int failed = 0;

        try
        {
            String location = IScriptPlayer.class.getProtectionDomain().getCodeSource().getLocation().toString();

            if (location.startsWith("jar:"))
            {
                location = location.substring(4);
            }

            int bang = location.indexOf("!/");

            if (bang >= 0)
            {
                location = location.substring(0, bang);
            }

            File source = new File(new java.net.URI(location));

            if (!source.isFile())
            {
                log("Mappet source is not a file: " + source);

                return;
            }

            ZipFile zip = new ZipFile(source);

            try
            {
                Enumeration<? extends ZipEntry> entries = zip.entries();

                while (entries.hasMoreElements())
                {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();

                    if (!(name.startsWith(root) || name.startsWith("mchorse/mappet/api/ui/")) || !name.endsWith(".class") || name.indexOf('$') >= 0)
                    {
                        continue;
                    }

                    CLASS_NAMES.add(name.substring(name.lastIndexOf('/') + 1, name.length() - 6));

                    try
                    {
                        InputStream in = zip.getInputStream(entry);

                        try
                        {
                            new ClassReader(in).accept(new Collector(signatures),
                                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                            classes += 1;
                        }
                        finally
                        {
                            in.close();
                        }
                    }
                    catch (Throwable e)
                    {
                        failed += 1;
                        log("Failed to read " + name + ": " + e);
                    }
                }
            }
            finally
            {
                zip.close();
            }
        }
        catch (Throwable e)
        {
            log("Autocomplete scan failed: " + e);
        }

        log("Classes read: " + classes + ", failed: " + failed);
    }

    private static void scanFallback(Map<String, Set<String>> signatures)
    {
        log("Autocomplete: using fallback list");

        for (Class<?> clazz : FALLBACK)
        {
            CLASS_NAMES.add(clazz.getSimpleName());

            Method[] all;

            try
            {
                all = clazz.getMethods();
            }
            catch (Throwable e)
            {
                continue;
            }

            for (Method method : all)
            {
                if (method.getDeclaringClass() == Object.class || !Modifier.isPublic(method.getModifiers()))
                {
                    continue;
                }

                StringBuilder args = new StringBuilder();
                Class<?>[] types = method.getParameterTypes();

                for (int i = 0; i < types.length; i++)
                {
                    args.append(i > 0 ? ", " : "").append(types[i].getSimpleName());
                }

                Set<String> set = signatures.get(method.getName());

                if (set == null)
                {
                    set = new TreeSet<String>();
                    signatures.put(method.getName(), set);
                }

                set.add(args + "|" + method.getReturnType().getSimpleName());
            }
        }
    }

    private static synchronized Map<String, MethodInfo> getMethods()
    {
        if (methods == null)
        {
            Map<String, Set<String>> signatures = new TreeMap<String, Set<String>>();

            scanJar(signatures);

            if (signatures.isEmpty())
            {
                scanFallback(signatures);
            }

            methods = new TreeMap<String, MethodInfo>();

            for (Map.Entry<String, Set<String>> entry : signatures.entrySet())
            {
                Set<String> set = entry.getValue();
                String first = set.iterator().next();
                int bar = first.lastIndexOf('|');

                MethodInfo info = new MethodInfo();

                info.params = first.substring(0, bar);
                info.ret = first.substring(bar + 1);
                info.overloads = set.size();

                for (String sig : set)
                {
                    if (!sig.startsWith("|"))
                    {
                        info.hasArgs = true;

                        break;
                    }
                }

                methods.put(entry.getKey(), info);
                RETURNS.put(entry.getKey(), info.ret);
            }

            log("Autocomplete: " + methods.size() + " method names, " + CLASS_NAMES.size() + " classes");
        }

        return methods;
    }

    /* ===== Переменные, параметры и функции из текста скрипта ===== */

    private static void addParams(String params, Map<String, Ident> out, boolean isMain)
    {
        if (params == null)
        {
            return;
        }

        String[] parts = params.split(",");

        for (int i = 0; i < parts.length; i++)
        {
            String name = parts[i].trim();
            int eq = name.indexOf('=');

            if (eq >= 0)
            {
                name = name.substring(0, eq).trim();
            }

            if (IDENT.matcher(name).matches() && !out.containsKey(name))
            {
                String type = isMain && i == 0 && CLASS_NAMES.contains("IScriptEvent") ? "IScriptEvent" : "Parameter";

                out.put(name, new Ident(name, IC_PARAM, type));
            }
        }
    }

    private static String inferType(String expr)
    {
        if (expr == null)
        {
            return "Variable";
        }

        Matcher matcher = CALL.matcher(expr);
        String last = null;

        while (matcher.find())
        {
            last = matcher.group(1);
        }

        if (last != null)
        {
            String type = RETURNS.get(last);

            if (type != null && !type.equals("void"))
            {
                return type;
            }

            return "Variable";
        }

        matcher = PROP.matcher(expr);

        while (matcher.find())
        {
            last = matcher.group(1);
        }

        if (last != null)
        {
            String cap = Character.toUpperCase(last.charAt(0)) + last.substring(1);
            String type = RETURNS.get("get" + cap);

            if (type == null)
            {
                type = RETURNS.get("is" + cap);
            }

            if (type != null && !type.equals("void"))
            {
                return type;
            }
        }

        return "Variable";
    }

    /**
     * Порядок как на скриншотах: параметры, переменные, функции
     */
    private static List<Ident> collectIdentifiers(String text)
    {
        Map<String, Ident> params = new LinkedHashMap<String, Ident>();
        Map<String, Ident> vars = new LinkedHashMap<String, Ident>();
        Map<String, Ident> funcs = new LinkedHashMap<String, Ident>();

        Matcher matcher = FUNC.matcher(text);

        while (matcher.find())
        {
            String name = matcher.group(1);

            if (name != null && !funcs.containsKey(name))
            {
                funcs.put(name, new Ident(name, IC_FUNC, "Function"));
            }

            addParams(matcher.group(2), params, "main".equals(name));
        }

        matcher = ARROW.matcher(text);

        while (matcher.find())
        {
            addParams(matcher.group(1), params, false);

            String single = matcher.group(2);

            if (single != null && !params.containsKey(single))
            {
                params.put(single, new Ident(single, IC_PARAM, "Parameter"));
            }
        }

        matcher = DECL.matcher(text);

        while (matcher.find())
        {
            String name = matcher.group(1);

            if (!vars.containsKey(name))
            {
                vars.put(name, new Ident(name, IC_VAR, inferType(matcher.group(2))));
            }
        }

        List<Ident> out = new ArrayList<Ident>(params.values());
        Set<String> names = new HashSet<String>(params.keySet());

        for (Ident ident : vars.values())
        {
            if (names.add(ident.name))
            {
                out.add(ident);
            }
        }

        for (Ident ident : funcs.values())
        {
            if (names.add(ident.name))
            {
                out.add(ident);
            }
        }

        return out;
    }

    /* ===== Подсказки ===== */

    private void closePopup()
    {
        this.items.clear();
        this.popVisible = false;
        this.popHighlight = Float.NaN;
    }

    private void addItem(Item item, Set<String> seen)
    {
        if (seen.add(item.insert))
        {
            this.items.add(item);
        }
    }

    private void updateSuggestions()
    {
        this.closePopup();

        if (ModConfig.enableAutocomplete != null && !ModConfig.enableAutocomplete.get()) {
            return;
        }

        if (!this.isFocused() || this.isSelected() || !this.hasLine(this.cursor.line))
        {
            return;
        }

        String line = this.getLines().get(this.cursor.line).text;
        int end = Math.min(this.cursor.offset, line.length());
        int start = end;

        while (start > 0 && Character.isJavaIdentifierPart(line.charAt(start - 1)))
        {
            start -= 1;
        }

        String word = line.substring(start, end);
        boolean dotted = start > 0 && line.charAt(start - 1) == '.';

        /* Последний непробельный символ перед словом */
        int p = start - 1;

        while (p >= 0 && line.charAt(p) == ' ')
        {
            p -= 1;
        }

        char before = p >= 0 ? line.charAt(p) : 0;
        boolean inCall = before == '(' || before == ',';

        String lower = word.toLowerCase();
        Map<String, MethodInfo> all = getMethods();
        Set<String> seen = new HashSet<String>();

        if (dotted)
        {
            for (Map.Entry<String, MethodInfo> entry : all.entrySet())
            {
                String name = entry.getKey();
                MethodInfo info = entry.getValue();

                if (name.toLowerCase().startsWith(lower) && !name.equals(word))
                {
                    String extra = info.overloads > 1 ? "  +" + (info.overloads - 1) : "";

                    this.addItem(new Item(name + "(" + info.params + ")", info.ret, extra, IC_METHOD,
                        info.hasArgs ? CALL_ARGS : CALL_EMPTY, name), seen);
                }
            }

            this.soft = false;
        }
        else
        {
            if (word.isEmpty())
            {
                if (!this.force && !inCall)
                {
                    return;
                }
            }
            else if (word.length() < (inCall ? 1 : 2))
            {
                return;
            }

            for (Ident ident : collectIdentifiers(this.getText()))
            {
                if (!ident.name.equals(word) && ident.name.toLowerCase().startsWith(lower))
                {
                    this.addItem(new Item(ident.name, ident.type, "", ident.icon, PLAIN, ident.name), seen);
                }
            }

            if (SHOW_TYPE_GLOBALS)
            {
                for (String[] global : TYPE_GLOBALS)
                {
                    if (CLASS_NAMES.contains(global[1]) && !global[0].equals(word) && global[0].toLowerCase().startsWith(lower))
                    {
                        this.addItem(new Item(global[0], global[1], "", IC_GLOBAL, PLAIN, global[0]), seen);
                    }
                }
            }

            for (String name : GLOBALS)
            {
                if (!name.equals(word) && name.toLowerCase().startsWith(lower))
                {
                    this.addItem(new Item(name, null, "", IC_GLOBAL, PLAIN, name), seen);
                }
            }

            for (String name : KEYWORDS)
            {
                if (!name.equals(word) && name.startsWith(lower))
                {
                    this.addItem(new Item(name, null, "", IC_KEYWORD, PLAIN, name), seen);
                }
            }

            this.soft = word.isEmpty();
        }

        /*
         * Fuzzy fallback: if there are no prefix matches, also offer names
         * containing the typed fragment. This is especially useful for long
         * API method names (for example typing "sound" can find playSound).
         */
        if (this.items.isEmpty() && !word.isEmpty())
        {
            if (dotted)
            {
                for (Map.Entry<String, MethodInfo> entry : all.entrySet())
                {
                    String name = entry.getKey();
                    MethodInfo info = entry.getValue();
                    if (name.toLowerCase().contains(lower) && !name.equals(word))
                    {
                        String extra = info.overloads > 1 ? "  +" + (info.overloads - 1) : "";
                        this.addItem(new Item(name + "(" + info.params + ")", info.ret, extra, IC_METHOD,
                            info.hasArgs ? CALL_ARGS : CALL_EMPTY, name), seen);
                    }
                }
            }
            else
            {
                for (Ident ident : collectIdentifiers(this.getText()))
                {
                    if (!ident.name.equals(word) && ident.name.toLowerCase().contains(lower))
                    {
                        this.addItem(new Item(ident.name, ident.type, "match", ident.icon, PLAIN, ident.name), seen);
                    }
                }
                for (String name : GLOBALS)
                {
                    if (!name.equals(word) && name.toLowerCase().contains(lower))
                    {
                        this.addItem(new Item(name, null, "match", IC_GLOBAL, PLAIN, name), seen);
                    }
                }
            }
        }

        if (this.items.isEmpty())
        {
            return;
        }

        int width = 0;

        for (Item item : this.items)
        {
            int w = this.font.getStringWidth(item.display);

            if (item.type != null)
            {
                w += this.font.getStringWidth(" : " + item.type);
            }

            w += this.font.getStringWidth(item.extra);
            width = Math.max(width, w);
        }

        this.contentWidth = Math.min(width, 340);
        this.prefix = word;
        this.selected = 0;
        this.scroll = 0;
    }

    private void ensureVisible()
    {
        if (this.selected < this.scroll)
        {
            this.scroll = this.selected;
        }
        else if (this.selected >= this.scroll + MAX_ROWS)
        {
            this.scroll = this.selected - MAX_ROWS + 1;
        }
    }

    private void accept()
    {
        int[] before = this.snapshot();

        Item item = this.items.get(this.selected);
        String insert = item.insert;
        int kind = item.insertKind;
        int length = this.prefix.length();

        /* если справа уже стоит скобка, свою не добавляем */
        String line = this.getLines().get(this.cursor.line).text;
        boolean hasParen = this.cursor.offset < line.length() && line.charAt(this.cursor.offset) == '(';
        boolean brackets = kind != PLAIN && !hasParen;

        this.closePopup();

        if (length > 0)
        {
            /* выделяем уже набранную часть слова, pasteText её заменит */
            this.selection.set(this.cursor.line, this.cursor.offset - length);
        }

        this.pasteText(brackets ? insert + "()" : insert);

        if (brackets && kind == CALL_ARGS)
        {
            /* курсор внутрь скобок */
            this.moveCursor(-1, 0);
        }

        this.trackEdit(before);
    }

    private boolean insidePopup(int mx, int my)
    {
        return this.popVisible && mx >= this.popX && mx < this.popX + this.popW && my >= this.popY && my < this.popY + this.popH;
    }

    /* ===== Отслеживание набранных символов для плавного появления ===== */

    private int[] snapshot()
    {
        int lines = this.getLines().size();
        int line = this.cursor.line;
        int length = this.hasLine(line) ? this.getLines().get(line).text.length() : 0;

        return new int[] {this.isSelected() ? 1 : 0, lines, line, this.cursor.offset, length};
    }

    private void trackEdit(int[] before)
    {
        if (this.fades == null || FADE_MS <= 0)
        {
            return;
        }

        int lines = this.getLines().size();

        if (lines != before[1] || before[0] == 1 || this.isSelected())
        {
            /* номера строк сдвинулись или была замена выделения */
            this.fades.clear();

            return;
        }

        if (this.cursor.line != before[2] || !this.hasLine(this.cursor.line))
        {
            return;
        }

        int length = this.getLines().get(this.cursor.line).text.length();
        int delta = length - before[4];

        if (delta > 0 && this.cursor.offset == before[3] + delta)
        {
            for (Fade fade : this.fades)
            {
                if (fade.line == before[2] && fade.start >= before[3])
                {
                    fade.start += delta;
                    fade.end += delta;
                }
            }

            this.fades.add(new Fade(before[2], before[3], before[3] + delta, System.currentTimeMillis()));
        }
        else if (delta < 0)
        {
            Iterator<Fade> it = this.fades.iterator();

            while (it.hasNext())
            {
                if (it.next().line == before[2])
                {
                    it.remove();
                }
            }
        }
    }

    private void expireFades()
    {
        if (this.fades == null || this.fades.isEmpty())
        {
            return;
        }

        long now = System.currentTimeMillis();
        Iterator<Fade> it = this.fades.iterator();

        while (it.hasNext())
        {
            if (now - it.next().time >= FADE_MS)
            {
                it.remove();
            }
        }
    }

    @Override
    public void setText(String text)
    {
        super.setText(text);

        /* Вызывается и из конструктора родителя, когда наши поля ещё null */
        if (this.fades != null)
        {
            this.fades.clear();
            this.caretX = Float.NaN;
            this.hadSelection = false;
        }
    }

    /* ===== Ввод ===== */

    @Override
    protected boolean handleKeys(GuiContext context, TextEditUndo undo, boolean ctrl, boolean shift)
    {
        int[] before = this.snapshot();
        boolean result = this.handleKeysCore(context, undo, ctrl, shift);

        this.trackEdit(before);

        return result;
    }

    private boolean handleKeysCore(GuiContext context, TextEditUndo undo, boolean ctrl, boolean shift)
    {
        /* Ctrl+Пробел: открыть список вручную */
        if (ctrl && context.keyCode == Keyboard.KEY_SPACE)
        {
            this.force = true;
            this.updateSuggestions();
            this.force = false;

            return true;
        }

        if (!this.items.isEmpty() && !ctrl)
        {
            int key = context.keyCode;
            int size = this.items.size();

            if (key == Keyboard.KEY_UP)
            {
                this.selected = (this.selected - 1 + size) % size;
                this.ensureVisible();

                return true;
            }
            else if (key == Keyboard.KEY_DOWN)
            {
                this.selected = (this.selected + 1) % size;
                this.ensureVisible();

                return true;
            }
            else if (key == Keyboard.KEY_TAB || (key == Keyboard.KEY_RETURN && !this.soft))
            {
                this.accept();

                return true;
            }
            else if (key == Keyboard.KEY_RETURN)
            {
                /* на пустом слове Enter - обычный перенос строки */
                this.closePopup();
            }
        }

        boolean result = super.handleKeys(context, undo, ctrl, shift);

        this.updateSuggestions();

        return result;
    }

    @Override
    public boolean keyTyped(GuiContext context)
    {
        if (!this.items.isEmpty() && context.keyCode == Keyboard.KEY_ESCAPE)
        {
            this.closePopup();

            return true;
        }

        return super.keyTyped(context);
    }

    @Override
    public boolean mouseClicked(GuiContext context)
    {
        if (!this.items.isEmpty())
        {
            if (this.insidePopup(context.mouseX, context.mouseY))
            {
                if (context.mouseButton == 0)
                {
                    int row = (context.mouseY - this.popY - 1) / ROW;
                    int index = this.scroll + row;

                    if (row >= 0 && index < this.items.size())
                    {
                        this.selected = index;
                        this.accept();
                    }
                }

                return true;
            }

            this.closePopup();
        }

        return super.mouseClicked(context);
    }

    @Override
    public boolean mouseScrolled(GuiContext context)
    {
        if (!this.items.isEmpty() && this.insidePopup(context.mouseX, context.mouseY))
        {
            int wheel = Mouse.getEventDWheel();
            int max = Math.max(0, this.items.size() - MAX_ROWS);

            if (wheel != 0)
            {
                this.scroll = Math.max(0, Math.min(max, this.scroll + (wheel > 0 ? -1 : 1)));
            }

            return true;
        }

        return super.mouseScrolled(context);
    }

    /* ===== Анимация курсора и выделения ===== */

    /**
     * Обновить положения курсора и выделения. Если animate = false,
     * значения сразу ставятся в цель (например, при выделении мышью)
     */
    private void updateAnimation(boolean animate)
    {
        Vector2d c = this.getCursorPosition(this.cursor);
        float tx = (float) c.x + this.horizontal.scroll;
        float ty = (float) c.y + this.vertical.scroll;

        if (!animate || Float.isNaN(this.caretX))
        {
            this.caretX = tx;
            this.caretY = ty;
        }
        else
        {
            float f = ease(this.frameDt, CARET_SPEED);

            this.caretX += (tx - this.caretX) * f;
            this.caretY += (ty - this.caretY) * f;
        }

        this.caretMoving = Math.abs(tx - this.caretX) > 0.5F || Math.abs(ty - this.caretY) > 0.5F;

        boolean selected = this.isSelected() && this.hasLine(this.selection.line);

        this.selVisible = selected;

        if (selected)
        {
            Vector2d a = this.getCursorPosition(this.getMin());
            Vector2d b = this.getCursorPosition(this.getMax());

            float minX = (float) a.x + this.horizontal.scroll;
            float minY = (float) a.y + this.vertical.scroll;
            float maxX = (float) b.x + this.horizontal.scroll;
            float maxY = (float) b.y + this.vertical.scroll;

            if (!animate)
            {
                this.selMinX = minX;
                this.selMinY = minY;
                this.selMaxX = maxX;
                this.selMaxY = maxY;
            }
            else
            {
                if (!this.hadSelection)
                {
                    /* выделение вырастает из точки, где оно началось */
                    Vector2d anchor = this.getCursorPosition(this.selection);
                    float ax = (float) anchor.x + this.horizontal.scroll;
                    float ay = (float) anchor.y + this.vertical.scroll;

                    this.selMinX = this.selMaxX = ax;
                    this.selMinY = this.selMaxY = ay;
                }

                float f = ease(this.frameDt, SELECTION_SPEED);

                this.selMinX += (minX - this.selMinX) * f;
                this.selMinY += (minY - this.selMinY) * f;
                this.selMaxX += (maxX - this.selMaxX) * f;
                this.selMaxY += (maxY - this.selMaxY) * f;
            }
        }

        this.hadSelection = selected;
    }

    /**
     * Рисуем свои выделение и курсор перед текстом (как и оригинал)
     */
    @Override
    protected void drawBackground()
    {
        super.drawBackground();

        if (!this.overlay || this.drawContext == null)
        {
            return;
        }

        GuiContext context = this.drawContext;

        GuiDraw.scissor(this.area.x, this.area.y, this.area.w, this.area.h, context);

        int ox = this.area.x + this.padding - this.horizontal.scroll;
        int oy = this.area.y + this.padding - this.vertical.scroll;

        if (this.selVisible)
        {
            this.drawSelectionRects(
                ox + Math.round(this.selMinX), oy + Math.round(this.selMinY),
                ox + Math.round(this.selMaxX), oy + Math.round(this.selMaxY));
        }

        int cx = ox + Math.round(this.caretX);
        int cy = oy + Math.round(this.caretY);
        int alpha = this.caretMoving ? 255 : (int) (Math.sin((context.tick + context.partialTicks) / 2D) * 127.5 + 127.5);

        Gui.drawRect(cx, cy - 1, cx + 1, cy + this.font.FONT_HEIGHT + 1, (alpha << 24) + 0xffffff);

        GuiDraw.unscissor(context);
    }

    /**
     * Копия отрисовки выделения из оригинала, но с нашими координатами
     */
    private void drawSelectionRects(int x1, int y1, int x2, int y2)
    {
        final int selectionPad = 2;
        int color = ColorUtils.HALF_BLACK + McLib.primaryColor.get();

        boolean middle = y2 > y1 + this.lineHeight;
        boolean bottom = y2 > y1;

        int endX = bottom || middle ? this.area.ex() : x2 + selectionPad;
        int endY = bottom && !middle ? y2 : y1 + this.font.FONT_HEIGHT;

        if (!bottom && !middle)
        {
            endY += selectionPad;
        }

        Gui.drawRect(x1 - selectionPad, y1 - selectionPad, endX, endY, color);

        if (middle)
        {
            Gui.drawRect(this.area.x, y1 + this.font.FONT_HEIGHT, this.area.ex(), y2, color);
        }

        if (bottom)
        {
            Gui.drawRect(this.area.x, y2, x2 + selectionPad, y2 + this.font.FONT_HEIGHT + selectionPad, color);
        }
    }

    /**
     * Плавное появление набранных символов: поверх них рисуем цвет фона,
     * который постепенно становится прозрачным
     */
    @Override
    protected void drawTextLine(String line, int i, int j, int nx, int ny)
    {
        super.drawTextLine(line, i, j, nx, ny);

        if (this.fades == null || this.fades.isEmpty() || this.wrapping || j != 0)
        {
            return;
        }

        long now = System.currentTimeMillis();
        int bg = ColorUtils.multiplyColor(this.getHighlighter().getStyle().background, 0.8F) & 0xffffff;

        for (Fade fade : this.fades)
        {
            if (fade.line != i || fade.end > line.length() || fade.start >= fade.end)
            {
                continue;
            }

            float progress = Math.min(1F, (now - fade.time) / (float) FADE_MS);

            progress = progress * progress * (3F - 2F * progress);

            int alpha = (int) ((1F - progress) * 255F);

            if (alpha <= 0)
            {
                continue;
            }

            int x1 = nx + this.textWidthTo(i, line, fade.start);
            int x2 = nx + this.textWidthTo(i, line, fade.end);

            Gui.drawRect(x1, ny - 1, x2, ny + this.font.FONT_HEIGHT + 1, (alpha << 24) + bg);
        }
    }

    @Override
    public void draw(GuiContext context)
    {
        this.popVisible = false;
        this.drawContext = context;

        long now = System.nanoTime();

        this.frameDt = Math.min((now - this.lastNanos) / 1_000_000_000F, 0.25F);
        this.lastNanos = now;

        this.expireFades();

        boolean canAnimate = this.isFocused() && this.hasLine(this.cursor.line);
        boolean animate = canAnimate && !Mouse.isButtonDown(0);

        this.overlay = false;

        int savedCursorLine = this.cursor.line;
        int savedSelLine = this.selection.line;
        int savedSelOffset = this.selection.offset;
        boolean hiddenSelection = false;

        if (canAnimate)
        {
            this.updateAnimation(animate);
        }
        else
        {
            this.caretX = Float.NaN;
            this.hadSelection = false;
        }

        if (animate)
        {
            /* прячем оригинальные курсор и выделение, рисуем свои */
            this.overlay = true;
            this.cursor.line = -1;

            if (this.selVisible)
            {
                this.selection.set(-1, 0);
                hiddenSelection = true;
            }
        }

        try
        {
            super.draw(context);
        }
        finally
        {
            if (this.overlay)
            {
                this.cursor.line = savedCursorLine;

                if (hiddenSelection && this.selection.line == -1)
                {
                    this.selection.set(savedSelLine, savedSelOffset);
                }
            }

            this.overlay = false;
        }

        if (this.items.isEmpty())
        {
            return;
        }

        if (!this.isFocused() || !this.hasLine(this.cursor.line))
        {
            this.closePopup();

            return;
        }

        this.drawPopup(context);
    }

    /* ===== Отрисовка списка ===== */

    private void drawIcon(int icon, int x, int y, int color, int bg)
    {
        switch (icon)
        {
            case IC_PARAM:
                /* квадрат с плюсом */
                Gui.drawRect(x, y, x + 10, y + 1, color);
                Gui.drawRect(x, y + 9, x + 10, y + 10, color);
                Gui.drawRect(x, y, x + 1, y + 10, color);
                Gui.drawRect(x + 9, y, x + 10, y + 10, color);
                Gui.drawRect(x + 4, y + 2, x + 6, y + 8, color);
                Gui.drawRect(x + 2, y + 4, x + 8, y + 6, color);
                break;
            case IC_VAR:
                /* закладка */
                Gui.drawRect(x + 2, y, x + 8, y + 10, color);
                Gui.drawRect(x + 4, y + 7, x + 6, y + 10, bg);
                break;
            case IC_FUNC:
                this.font.drawString("{}", x - 1, y + 1, color);
                break;
            case IC_GLOBAL:
                /* кружок */
                Gui.drawRect(x + 2, y, x + 8, y + 10, color);
                Gui.drawRect(x, y + 2, x + 10, y + 8, color);
                Gui.drawRect(x + 1, y + 1, x + 9, y + 9, color);
                break;
            case IC_KEYWORD:
                /* плюс */
                Gui.drawRect(x + 4, y, x + 6, y + 10, color);
                Gui.drawRect(x, y + 4, x + 10, y + 6, color);
                break;
            default:
                /* метод: кубик */
                Gui.drawRect(x + 1, y + 1, x + 9, y + 9, color);
                Gui.drawRect(x + 3, y + 3, x + 7, y + 7, bg);
                break;
        }
    }

    private void drawPopup(GuiContext context)
    {
        Vector2d pos = this.getCursorPosition(this.cursor);

        int size = this.items.size();
        int rows = Math.min(size, MAX_ROWS);
        boolean scrollbar = size > rows;

        this.scroll = Math.max(0, Math.min(this.scroll, size - rows));

        int w = Math.max(130, TEXT_X + this.contentWidth + 10 + (scrollbar ? 6 : 0));
        int h = rows * ROW + 2;
        int x = this.area.x + this.padding + (int) pos.x - this.font.getStringWidth(this.prefix);
        int y = this.area.y + this.padding + (int) pos.y + this.lineHeight - 1;

        GuiScreen screen = this.mc.currentScreen;

        if (screen != null)
        {
            if (y + h > screen.height)
            {
                y = this.area.y + this.padding + (int) pos.y - h;
            }

            x = Math.max(2, Math.min(x, screen.width - w));
        }

        this.popVisible = true;
        this.popX = x;
        this.popY = y;
        this.popW = w;
        this.popH = h;

        int primary = McLib.primaryColor.get();

        /* Цвета из темы редактора (theme editor) */
        SyntaxStyle style = this.getHighlighter().getStyle();
        boolean shadow = style.shadow;
        int bg = 0xf2000000 | (ColorUtils.multiplyColor(style.background, 0.6F) & 0xffffff);
        int cText = 0xff000000 | style.other;
        int cType = 0xff000000 | style.secondary;
        int cFunc = 0xff000000 | style.identifier;
        int cVar = 0xff000000 | style.special;
        int cKeyword = 0xff000000 | style.primary;
        int cComment = 0xff000000 | style.comments;

        /* Рамка, фон и акцентная полоса слева */
        Gui.drawRect(x - 2, y - 1, x + w + 1, y + h + 1, 0xff000000);
        Gui.drawRect(x, y, x + w, y + h, bg);
        Gui.drawRect(x - 2, y - 1, x, y + h + 1, 0xff000000 + primary);

        boolean inside = this.insidePopup(context.mouseX, context.mouseY);

        /* Плавная подсветка выбранной строки */
        float targetRow = this.selected * ROW;

        if (Float.isNaN(this.popHighlight))
        {
            this.popHighlight = targetRow;
        }
        else
        {
            this.popHighlight += (targetRow - this.popHighlight) * ease(this.frameDt, POPUP_SPEED);
        }

        int hy = y + 1 + Math.round(this.popHighlight) - this.scroll * ROW;
        int top = Math.max(hy, y + 1);
        int bottom = Math.min(hy + ROW, y + h - 1);

        if (bottom > top)
        {
            Gui.drawRect(x, top, x + w, bottom, 0xaa000000 + primary);
        }

        for (int i = 0; i < rows; i++)
        {
            int index = this.scroll + i;
            Item item = this.items.get(index);
            int ry = y + 1 + i * ROW;
            boolean hover = inside && context.mouseY >= ry && context.mouseY < ry + ROW;

            int iconColor;

            switch (item.icon)
            {
                case IC_VAR: iconColor = cVar; break;
                case IC_FUNC: iconColor = cFunc; break;
                case IC_KEYWORD: iconColor = cKeyword; break;
                case IC_METHOD: iconColor = cType; break;
                default: iconColor = cText; break;
            }

            this.drawIcon(item.icon, x + 5, ry + (ROW - 10) / 2, iconColor, bg);

            /* строка под мышью подсвечивается цветом special из темы */
            int nameColor = hover ? cVar : cText;
            int typeColor = hover ? cVar : cType;
            int tx = x + TEXT_X;
            int ty = ry + (ROW - this.font.FONT_HEIGHT) / 2 + 1;

            this.font.drawString(item.display, tx, ty, nameColor, shadow);
            tx += this.font.getStringWidth(item.display);

            if (item.type != null)
            {
                this.font.drawString(" : ", tx, ty, nameColor, shadow);
                tx += this.font.getStringWidth(" : ");

                this.font.drawString(item.type, tx, ty, typeColor, shadow);
                tx += this.font.getStringWidth(item.type);
            }

            if (!item.extra.isEmpty())
            {
                this.font.drawString(item.extra, tx, ty, cComment, shadow);
            }
        }

        /* Полоса прокрутки */
        if (scrollbar)
        {
            int barH = Math.max(8, (h - 2) * rows / size);
            int barY = y + 1 + (h - 2 - barH) * this.scroll / (size - rows);

            Gui.drawRect(x + w - 4, y + 1, x + w - 1, y + h - 1, 0x33ffffff);
            Gui.drawRect(x + w - 4, barY, x + w - 1, barY + barH, 0xcc000000 + primary);
        }
    }
}