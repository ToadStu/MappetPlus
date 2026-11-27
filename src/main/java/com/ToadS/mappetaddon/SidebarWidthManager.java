package com.ToadS.mappetaddon;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

import mchorse.mappet.client.gui.panels.GuiMappetDashboardPanel;
import mchorse.mappet.client.gui.panels.GuiServerSettingsPanel;
import mchorse.mclib.client.gui.framework.elements.GuiElement;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import mchorse.mclib.events.RegisterDashboardPanels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Mouse;

/** Resizable right-side panels. Widths are stored independently for every panel. */
@SideOnly(Side.CLIENT)
public class SidebarWidthManager
{
    private static final int DEFAULT_WIDTH = 200;
    private static final int MIN_WIDTH = 130;
    private static final int MAX_WIDTH = 520;
    private static final Properties WIDTHS = new Properties();
    private static boolean loaded;

    @SubscribeEvent
    public void onRegisterPanels(RegisterDashboardPanels event)
    {
        for (Object object : event.dashboard.panels.panels)
        {
            if (object instanceof GuiMappetDashboardPanel)
            {
                installSidebar((GuiMappetDashboardPanel<?>) object);
            }
            else if (object instanceof GuiServerSettingsPanel)
            {
                installSettings((GuiServerSettingsPanel) object);
            }
        }
    }

    private static void installSidebar(GuiMappetDashboardPanel<?> panel)
    {
        if (panel.sidebar == null) return;
        String key = "sidebar." + panel.getClass().getSimpleName();
        int width = getInt(key, DEFAULT_WIDTH);
        panel.sidebar.flex().w(width);
        panel.resize();

        /* The base panel normally creates this button, but some panels remove it
           while constructing their own icon bar. Make sure HUD Scene has it too. */
        if (panel.toggleSidebar != null && !panel.iconBar.getChildren().contains(panel.toggleSidebar))
        {
            panel.iconBar.add(panel.toggleSidebar);
        }
        if (panel.toggleSidebar != null)
        {
            panel.toggleSidebar.setVisible(true);
        }

        panel.add(new SidebarHandle(panel, key));
    }

    private static void installSettings(GuiServerSettingsPanel panel)
    {
        String key = "settings.right_width";
        float fraction = getFloat(key, 0.5F);
        applySettingsWidth(panel, fraction);
        panel.add(new SettingsHandle(panel, key, fraction));
    }

    private static void applySettingsWidth(GuiServerSettingsPanel panel, float fraction)
    {
        fraction = clamp(fraction, 0.25F, 0.75F);
        float x = 1F - fraction;

        /* Keep the left states area and right triggers area complementary.
           Otherwise resizing the right side makes the two headers overlap. */
        panel.states.flex().w(x);
        panel.triggers.flex().x(x, 10).w(fraction, -20);
        panel.forgeTriggers.flex().x(x, 10).w(fraction, -20);
        panel.editor.flex().x(x).w(fraction);
        panel.globalTriggersLayout.flex().x(x).w(fraction);
        panel.forgeTriggersLayout.flex().x(x).w(fraction);
        panel.resize();
    }

    private static synchronized void load()
    {
        if (loaded) return;
        loaded = true;
        File file = getFile();
        if (file.isFile())
        {
            FileInputStream in = null;
            try
            {
                in = new FileInputStream(file);
                WIDTHS.load(in);
            }
            catch (Exception e) { e.printStackTrace(); }
            finally { try { if (in != null) in.close(); } catch (Exception ignored) {} }
        }
    }

    private static synchronized void save()
    {
        File file = getFile();
        FileOutputStream out = null;
        try
        {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            out = new FileOutputStream(file);
            WIDTHS.store(out, "Mappet+ independent panel widths");
        }
        catch (Exception e) { e.printStackTrace(); }
        finally { try { if (out != null) out.close(); } catch (Exception ignored) {} }
    }

    private static File getFile()
    {
        return new File(Minecraft.getMinecraft().mcDataDir, "config/mappetplus/panel_widths.properties");
    }

    private static int getInt(String key, int fallback)
    {
        load();
        try { return Integer.parseInt(WIDTHS.getProperty(key, String.valueOf(fallback))); }
        catch (Exception e) { return fallback; }
    }

    private static float getFloat(String key, float fallback)
    {
        load();
        try { return Float.parseFloat(WIDTHS.getProperty(key, String.valueOf(fallback))); }
        catch (Exception e) { return fallback; }
    }

    private static void put(String key, int value) { load(); WIDTHS.setProperty(key, String.valueOf(value)); save(); }
    private static void put(String key, float value) { load(); WIDTHS.setProperty(key, String.valueOf(value)); save(); }
    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }

    private static class SidebarHandle extends GuiElement
    {
        private final GuiMappetDashboardPanel<?> panel;
        private final String key;
        private boolean dragging;
        private boolean hover;

        SidebarHandle(GuiMappetDashboardPanel<?> panel, String key)
        {
            super(Minecraft.getMinecraft());
            this.panel = panel;
            this.key = key;
            this.ignored = false;
        }

        private boolean sidebarAvailable;

        private void updateArea()
        {
            /* Keep this helper element visible even while the sidebar is hidden.
               If the element itself becomes invisible, its draw() won't run again
               and it cannot notice that the sidebar was restored. */
            this.sidebarAvailable = this.panel.sidebar != null && this.panel.sidebar.isVisible();
            if (!this.sidebarAvailable)
            {
                this.dragging = false;
                this.area.set(0, 0, 0, 0);
                return;
            }
            this.area.set(this.panel.sidebar.area.x - 5, this.panel.sidebar.area.y, 10, this.panel.sidebar.area.h);
        }

        @Override
        public boolean mouseClicked(GuiContext context)
        {
            this.updateArea();
            if (context.mouseButton == 0 && this.sidebarAvailable && this.area.isInside(context))
            {
                this.dragging = true;
                return true;
            }
            return false;
        }

        @Override
        public void mouseReleased(GuiContext context)
        {
            if (this.dragging)
            {
                this.dragging = false;
                put(this.key, this.panel.sidebar.area.w);
            }
        }

        @Override
        public void draw(GuiContext context)
        {
            this.updateArea();
            if (!this.sidebarAvailable) return;
            this.hover = this.area.isInside(context);

            if (this.dragging)
            {
                if (Mouse.isButtonDown(0))
                {
                    int width = this.panel.area.ex() - context.mouseX;
                    width = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, width));
                    this.panel.sidebar.flex().w(width);
                    this.panel.resize();
                    this.updateArea();
                }
                else
                {
                    this.dragging = false;
                    put(this.key, this.panel.sidebar.area.w);
                }
            }

            /* Wide dark hit-zone with a bright, always-visible center rail. */
            Gui.drawRect(this.area.x, this.area.y, this.area.ex(), this.area.ey(),
                this.dragging || this.hover ? 0x665f8fc0 : 0x33202020);
            Gui.drawRect(this.area.x + 4, this.area.y, this.area.x + 6, this.area.ey(),
                this.dragging || this.hover ? 0xffe0e0e0 : 0xff888888);
            int mid = this.area.y + this.area.h / 2;
            Gui.drawRect(this.area.x + 2, mid - 10, this.area.x + 8, mid - 8, 0xffb0b0b0);
            Gui.drawRect(this.area.x + 2, mid - 2, this.area.x + 8, mid, 0xffb0b0b0);
            Gui.drawRect(this.area.x + 2, mid + 6, this.area.x + 8, mid + 8, 0xffb0b0b0);
        }
    }

    private static class SettingsHandle extends GuiElement
    {
        private final GuiServerSettingsPanel panel;
        private final String key;
        private float fraction;
        private boolean dragging;
        private boolean hover;

        SettingsHandle(GuiServerSettingsPanel panel, String key, float fraction)
        {
            super(Minecraft.getMinecraft());
            this.panel = panel;
            this.key = key;
            this.fraction = fraction;
        }

        private void updateArea()
        {
            int x = this.panel.area.x + Math.round(this.panel.area.w * (1F - this.fraction));
            this.area.set(x - 5, this.panel.area.y + 24, 10, Math.max(0, this.panel.area.h - 30));
        }

        @Override
        public boolean mouseClicked(GuiContext context)
        {
            this.updateArea();
            if (context.mouseButton == 0 && this.area.isInside(context))
            {
                this.dragging = true;
                return true;
            }
            return false;
        }

        @Override
        public void mouseReleased(GuiContext context)
        {
            if (this.dragging)
            {
                this.dragging = false;
                put(this.key, this.fraction);
            }
        }

        @Override
        public void draw(GuiContext context)
        {
            this.updateArea();
            this.hover = this.area.isInside(context);
            if (this.dragging)
            {
                if (Mouse.isButtonDown(0))
                {
                    this.fraction = clamp((this.panel.area.ex() - context.mouseX) / (float) Math.max(1, this.panel.area.w), 0.25F, 0.75F);
                    applySettingsWidth(this.panel, this.fraction);
                    this.updateArea();
                }
                else
                {
                    this.dragging = false;
                    put(this.key, this.fraction);
                }
            }
            Gui.drawRect(this.area.x, this.area.y, this.area.ex(), this.area.ey(),
                this.dragging || this.hover ? 0x665f8fc0 : 0x33202020);
            Gui.drawRect(this.area.x + 4, this.area.y, this.area.x + 6, this.area.ey(),
                this.dragging || this.hover ? 0xffe0e0e0 : 0xff888888);
            int mid = this.area.y + this.area.h / 2;
            Gui.drawRect(this.area.x + 2, mid - 10, this.area.x + 8, mid - 8, 0xffb0b0b0);
            Gui.drawRect(this.area.x + 2, mid - 2, this.area.x + 8, mid, 0xffb0b0b0);
            Gui.drawRect(this.area.x + 2, mid + 6, this.area.x + 8, mid + 8, 0xffb0b0b0);
        }
    }
}
