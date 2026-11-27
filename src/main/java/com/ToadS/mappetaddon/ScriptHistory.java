package com.ToadS.mappetaddon;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import mchorse.mappet.api.scripts.Script;
import mchorse.mappet.client.gui.GuiMappetDashboard;
import mchorse.mappet.client.gui.panels.GuiScriptPanel;
import mchorse.mappet.client.gui.scripts.GuiTextEditor;
import mchorse.mappet.client.gui.utils.overlays.GuiOverlay;
import mchorse.mappet.client.gui.utils.overlays.GuiOverlayPanel;
import mchorse.mclib.client.gui.framework.elements.GuiElement;
import mchorse.mclib.client.gui.framework.elements.GuiScrollElement;
import mchorse.mclib.client.gui.framework.elements.buttons.GuiButtonElement;
import mchorse.mclib.client.gui.framework.elements.buttons.GuiIconElement;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import mchorse.mclib.client.gui.framework.elements.utils.GuiLabel;
import mchorse.mclib.client.gui.utils.Icons;
import mchorse.mclib.client.gui.utils.keys.IKey;
import mchorse.mclib.events.RegisterDashboardPanels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/** Local, per-script, read-only revision history for the Mappet script editor. */
@SideOnly(Side.CLIENT)
public class ScriptHistory
{
    private static final int MAX_ENTRIES = 40;
    private static final long SAVE_DELAY_MS = 900L;
    private static final SimpleDateFormat DATE = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");

    private String activeId;
    private String observedCode;
    private String pendingCode;
    private long pendingSince;
    private long lastStoredAt;

    @SubscribeEvent
    public void onRegisterPanels(RegisterDashboardPanels event)
    {
        for (Object object : event.dashboard.panels.panels)
        {
            if (object instanceof GuiScriptPanel)
            {
                final GuiScriptPanel panel = (GuiScriptPanel) object;
                if (panel.iconBar.getChildren().size() > 5) continue;

                GuiIconElement history = new GuiIconElement(Minecraft.getMinecraft(), Icons.REVERSE, button ->
                {
                    Script data = panel.getData();
                    if (data == null) return;
                    GuiContext context = mchorse.mclib.client.gui.framework.GuiBase.getCurrent();
                    if (context != null)
                    {
                        GuiOverlay.addOverlay(context, new ScriptHistoryListOverlay(data.getId(), data.getId()), 0.78F, 0.78F);
                    }
                });
                history.tooltip(IKey.str("Script history"));
                history.flex().wh(16, 16);
                panel.iconBar.add(history);
                panel.resize();
            }
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event)
    {
        if (event.phase != TickEvent.Phase.END) return;

        Minecraft mc = Minecraft.getMinecraft();
        if (!(mc.currentScreen instanceof GuiMappetDashboard))
        {
            this.resetTracking();
            return;
        }

        GuiMappetDashboard dashboard = (GuiMappetDashboard) mc.currentScreen;
        GuiScriptPanel panel = dashboard.script;
        if (panel == null || dashboard.panels == null || dashboard.panels.view.delegate != panel)
        {
            this.resetTracking();
            return;
        }

        Script script = panel.getData();
        GuiTextEditor editor = panel.code;
        if (script == null || editor == null) return;

        String id = script.getId();
        String code = editor.getText();
        if (id == null) id = "unnamed";

        if (!id.equals(this.activeId))
        {
            this.activeId = id;
            this.observedCode = code;
            this.pendingCode = null;
            this.pendingSince = 0L;
            return;
        }

        if (this.observedCode == null || !this.observedCode.equals(code))
        {
            this.observedCode = code;
            this.pendingCode = code;
            this.pendingSince = System.currentTimeMillis();
        }

        if (this.pendingCode != null && System.currentTimeMillis() - this.pendingSince >= SAVE_DELAY_MS)
        {
            if (this.lastStoredAt == 0L || !this.pendingCode.equals(this.readLatestCode(id)))
            {
                String author = mc.player == null ? "Unknown" : mc.player.getName();
                this.store(id, author, this.pendingCode, System.currentTimeMillis());
                this.lastStoredAt = System.currentTimeMillis();
            }
            this.pendingCode = null;
        }
    }

    private void resetTracking()
    {
        this.activeId = null;
        this.observedCode = null;
        this.pendingCode = null;
        this.pendingSince = 0L;
        this.lastStoredAt = 0L;
    }

    private static File file(String id)
    {
        String safe = id == null ? "unnamed" : id.replaceAll("[^A-Za-z0-9._-]", "_");
        safe += "_" + Integer.toHexString(id == null ? 0 : id.hashCode());
        return new File(Minecraft.getMinecraft().mcDataDir, "config/mappetplus/script_history/" + safe + ".dat");
    }

    private static NBTTagCompound read(String id)
    {
        File file = file(id);
        if (!file.isFile()) return new NBTTagCompound();
        FileInputStream in = null;
        try
        {
            in = new FileInputStream(file);
            return CompressedStreamTools.readCompressed(in);
        }
        catch (Exception e) { return new NBTTagCompound(); }
        finally { try { if (in != null) in.close(); } catch (Exception ignored) {} }
    }

    private static void write(String id, NBTTagCompound root)
    {
        File file = file(id);
        FileOutputStream out = null;
        try
        {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            out = new FileOutputStream(file);
            CompressedStreamTools.writeCompressed(root, out);
        }
        catch (Exception e) { e.printStackTrace(); }
        finally { try { if (out != null) out.close(); } catch (Exception ignored) {} }
    }

    private void store(String id, String author, String code, long time)
    {
        NBTTagCompound root = read(id);
        NBTTagList list = root.getTagList("revisions", 10);
        if (list.tagCount() > 0)
        {
            NBTTagCompound latest = list.getCompoundTagAt(list.tagCount() - 1);
            if (latest.getString("code").equals(code)) return;
        }

        NBTTagCompound entry = new NBTTagCompound();
        entry.setString("author", author);
        entry.setString("code", code);
        entry.setLong("time", time);
        list.appendTag(entry);
        while (list.tagCount() > MAX_ENTRIES) list.removeTag(0);
        root.setTag("revisions", list);
        write(id, root);
    }

    private String readLatestCode(String id)
    {
        NBTTagList list = read(id).getTagList("revisions", 10);
        return list.tagCount() == 0 ? null : list.getCompoundTagAt(list.tagCount() - 1).getString("code");
    }

    private static List<Revision> revisions(String id)
    {
        List<Revision> result = new ArrayList<Revision>();
        NBTTagList list = read(id).getTagList("revisions", 10);
        for (int i = list.tagCount() - 1; i >= 0; i--)
        {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            result.add(new Revision(tag.getString("author"), tag.getString("code"), tag.getLong("time")));
        }
        return result;
    }

    private static class Revision
    {
        final String author;
        final String code;
        final long time;
        Revision(String author, String code, long time) { this.author = author; this.code = code; this.time = time; }
        String label() { return DATE.format(new Date(this.time)) + "  |  " + this.author; }
    }

    private static class ScriptHistoryListOverlay extends GuiOverlayPanel
    {
        ScriptHistoryListOverlay(final String id, String name)
        {
            super(Minecraft.getMinecraft(), IKey.str("Script history: " + name));
            List<Revision> entries = revisions(id);
            if (entries.isEmpty())
            {
                GuiLabel empty = new GuiLabel(this.mc, IKey.str("No script changes have been saved yet"));
                empty.flex().relative(this.content).xy(8, 8).w(1F, -16).h(20);
                this.content.add(empty);
                return;
            }

            GuiScrollElement scroll = new GuiScrollElement(this.mc);
            scroll.flex().relative(this.content).wh(1F, 1F);
            this.content.add(scroll);

            int y = 4;
            for (final Revision revision : entries)
            {
                GuiButtonElement row = new GuiButtonElement(this.mc, IKey.str(revision.label()), button ->
                {
                    GuiContext context = mchorse.mclib.client.gui.framework.GuiBase.getCurrent();
                    if (context != null)
                    {
                        GuiOverlay.addOverlay(context, new ScriptHistoryViewOverlay(revision), 0.82F, 0.82F);
                    }
                });
                row.flex().relative(scroll).xy(4, y).w(1F, -8).h(24);
                scroll.add(row);
                y += 28;
            }
        }
    }


    /** Keeps the normal editor rendering and scrolling, but consumes all keyboard input. */
    private static class ReadOnlyCodeEditor extends GuiTextEditor
    {
        ReadOnlyCodeEditor(Minecraft mc) { super(mc, null); }

        @Override
        public boolean keyTyped(GuiContext context)
        {
            return true;
        }
    }

    private static class ScriptHistoryViewOverlay extends GuiOverlayPanel
    {
        ScriptHistoryViewOverlay(final Revision revision)
        {
            super(Minecraft.getMinecraft(), IKey.str("Revision — " + revision.author + " — " + DATE.format(new Date(revision.time))));

            GuiTextEditor code = new ReadOnlyCodeEditor(this.mc);
            code.background();
            code.setText(revision.code);
            code.flex().relative(this.content).xy(0, 0).w(1F).h(1F, -34);
            this.content.add(code);

            GuiButtonElement copy = new GuiButtonElement(this.mc, IKey.str("Copy code"), button ->
            {
                GuiScreen.setClipboardString(revision.code);
            });
            copy.flex().relative(this.content).x(0).y(1F, -28).w(1F).h(24);
            this.content.add(copy);
        }
    }
}
