package com.ToadS.mappetaddon;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import mchorse.mappet.client.gui.GuiMappetDashboard;
import mchorse.mappet.client.gui.panels.GuiServerSettingsPanel;
import mchorse.mappet.network.Dispatcher;
import mchorse.mappet.network.common.content.PacketRequestStates;
import mchorse.mclib.McLib;
import mchorse.mclib.client.gui.framework.GuiBase;
import mchorse.mclib.client.gui.framework.elements.GuiElement;
import mchorse.mclib.client.gui.framework.elements.IGuiElement;
import mchorse.mclib.client.gui.framework.elements.buttons.GuiIconElement;
import mchorse.mclib.client.gui.framework.elements.list.GuiStringListElement;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import mchorse.mclib.client.gui.framework.elements.utils.GuiDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class StatesTargetDropdown
{
    /* Жёлтый цвет для "Server" (~) */
    private static final int SERVER_COLOR = 0xFFFFD54F;

    /* Запомненный target на сессию */
    private static String rememberedTarget = "~";

    private boolean patched;
    private GuiServerSettingsPanel patchedPanel;
    private Field lastStatesField;
    private Field lastTargetField;
    private Method saveMethod;

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event)
    {
        if (event.phase != TickEvent.Phase.END)
        {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();

        if (mc.player == null || mc.world == null)
        {
            return;
        }

        if (!(mc.currentScreen instanceof GuiBase))
        {
            return;
        }

        GuiMappetDashboard dashboard = GuiMappetDashboard.dashboard;

        if (dashboard == null || dashboard.settings == null)
        {
            return;
        }

        if (!this.patched || this.patchedPanel != dashboard.settings)
        {
            this.patchPanel(dashboard.settings);
        }
    }

    private void patchPanel(GuiServerSettingsPanel panel)
    {
        try
        {
            Field switchField = GuiServerSettingsPanel.class.getDeclaredField("statesSwitch");
            switchField.setAccessible(true);

            GuiIconElement statesSwitch = (GuiIconElement) switchField.get(panel);

            if (statesSwitch == null)
            {
                return;
            }

            this.lastStatesField = GuiServerSettingsPanel.class.getDeclaredField("lastStates");
            this.lastStatesField.setAccessible(true);

            this.lastTargetField = GuiServerSettingsPanel.class.getDeclaredField("lastTarget");
            this.lastTargetField.setAccessible(true);

            try
            {
                this.saveMethod = GuiServerSettingsPanel.class.getDeclaredMethod("save");
                this.saveMethod.setAccessible(true);
            }
            catch (NoSuchMethodException e)
            {
                this.saveMethod = null;
            }

            this.lastStatesField.set(panel, rememberedTarget);

            statesSwitch.callback = (b) -> this.openDropdown(panel, statesSwitch);

            this.patchedPanel = panel;
            this.patched = true;
        }
        catch (Exception e)
        {
            e.printStackTrace();
        }
    }

    private void openDropdown(GuiServerSettingsPanel panel, GuiIconElement button)
    {
       Minecraft mc = Minecraft.getMinecraft();
       GuiContext ctx = GuiBase.getCurrent();

       if (ctx == null || ctx.screen == null)
      {
           return;
      }

    GuiBase screen = ctx.screen;

        for (IGuiElement child : screen.root.getChildren())
        {
            if (child instanceof TargetDropdownPanel)
            {
                ((TargetDropdownPanel) child).removeFromParent();
                return;
            }
        }

        List<String> targets = new ArrayList<String>();
        targets.add("~");

        for (EntityPlayer player : mc.world.playerEntities)
        {
            targets.add(player.getGameProfile().getName());
        }

        TargetDropdownPanel dropdown = new TargetDropdownPanel(mc, targets, rememberedTarget, (target) ->
        {
            if (target == null || target.isEmpty())
            {
                return;
            }

            rememberedTarget = target;

            try
            {
                if (this.saveMethod != null)
                {
                    this.saveMethod.invoke(panel);
                }

                this.lastStatesField.set(panel, target);
                this.lastTargetField.set(panel, target);
            }
            catch (Exception e)
            {
                e.printStackTrace();
            }

            Dispatcher.sendToServer(new PacketRequestStates(target));
        });

        int w = dropdown.calcWidth(mc);
        int h = dropdown.calcHeight(targets.size());
        int x = button.area.ex() - w;
        int y = button.area.ey() + 2;

        if (x < 4)
        {
            x = 4;
        }

        int screenH = screen.root.area.h;

        if (screenH > 0 && y + h > screenH - 4)
        {
            y = button.area.y - h - 2;
        }

        dropdown.flex().xy(x, y).wh(w, h);
        dropdown.resize();

        screen.root.add(dropdown);
    }

    public static class TargetDropdownPanel extends GuiElement
    {
        private final TargetList list;
        private final Consumer<String> onSelect;

        public TargetDropdownPanel(Minecraft mc, List<String> targets, String current, Consumer<String> onSelect)
        {
            super(mc);

            this.onSelect = onSelect;

            this.list = new TargetList(mc, (selected) ->
            {
                if (selected != null && !selected.isEmpty())
                {
                    String value = selected.get(0);
                    this.removeFromParent();
                    this.onSelect.accept(value);
                }
            });

            this.list.background(0xEE101010);
            this.list.add(targets);

            this.list.getList().sort((a, b) ->
            {
                if ("~".equals(a)) return -1;
                if ("~".equals(b)) return 1;
                return a.compareToIgnoreCase(b);
            });
            this.list.update();
            this.list.setCurrentScroll(current);

            this.list.flex().relative(this).wh(1F, 1F);
            this.add(this.list);
        }

        public int calcWidth(Minecraft mc)
        {
            int max = mc.fontRenderer.getStringWidth("Server") + 16;

            for (EntityPlayer player : mc.world.playerEntities)
            {
                int w = mc.fontRenderer.getStringWidth(player.getGameProfile().getName()) + 16;
                if (w > max)
                {
                    max = w;
                }
            }

            return Math.max(80, Math.min(max, 180));
        }

        public int calcHeight(int count)
        {
            int item = 16;
            int maxVisible = 8;
            int n = Math.min(count, maxVisible);

            return n * item + 4;
        }

        @Override
        public boolean mouseClicked(GuiContext context)
        {
            if (!this.area.isInside(context))
            {
                this.removeFromParent();
                return false;
            }

            return super.mouseClicked(context);
        }

        @Override
        public void draw(GuiContext context)
        {
            int color = McLib.primaryColor.get();

            GuiDraw.drawDropShadow(this.area.x, this.area.y, this.area.ex(), this.area.ey(), 6,
                0x44000000 + color, color);
            this.area.draw(0xFF000000);

            super.draw(context);
        }
    }

    public static class TargetList extends GuiStringListElement
    {
        public TargetList(Minecraft mc, Consumer<List<String>> callback)
        {
            super(mc, callback);
            this.scroll.scrollItemSize = 16;
        }

        @Override
        protected String elementToString(String element)
        {
            return "~".equals(element) ? "Server" : element;
        }

        @Override
        protected void drawElementPart(String element, int i, int x, int y, boolean hover, boolean selected)
        {
            String label = this.elementToString(element);
            int color;

            if ("~".equals(element))
            {
                color = hover ? 0xFFFFF59D : SERVER_COLOR;
            }
            else
            {
                color = hover ? 0xFFFFF080 : 0xFFFFFFFF;
            }

            this.font.drawStringWithShadow(label, x + 6,
                y + this.scroll.scrollItemSize / 2 - this.font.FONT_HEIGHT / 2, color);
        }
    }
}