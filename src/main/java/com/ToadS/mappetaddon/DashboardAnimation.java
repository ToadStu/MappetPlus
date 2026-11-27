package com.ToadS.mappetaddon;

import java.lang.reflect.Method;

import mchorse.mclib.McLib;
import mchorse.mclib.client.gui.framework.elements.GuiPanelBase;
import mchorse.mclib.client.gui.framework.elements.IGuiElement;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import mchorse.mclib.client.gui.framework.elements.utils.GuiDrawable;
import mchorse.mclib.client.gui.mclib.GuiDashboardPanels;
import mchorse.mclib.client.gui.utils.Area;
import mchorse.mclib.events.RegisterDashboardPanels;
import mchorse.mclib.utils.Direction;
import net.minecraft.client.gui.Gui;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class DashboardAnimation
{
    /* Скорость скольжения: больше число - быстрее */
    private static final float SPEED = 15F;

    @SubscribeEvent
    public void onRegisterPanels(RegisterDashboardPanels event)
    {
        GuiDashboardPanels panels = event.dashboard.panels;

        if (panels.direction != Direction.LEFT)
        {
            return;
        }

        for (IGuiElement element : panels.getChildren())
        {
            if (element instanceof GuiDrawable)
            {
                GuiDrawable drawable = (GuiDrawable) element;

                drawable.callback = new Highlight(panels)::draw;

                break;
            }
        }
    }

    public static class Highlight
    {
        private final GuiDashboardPanels panels;
        private final Method drawBackground;
        private float currentY = Float.NaN;
        private long lastTime = System.nanoTime();

        public Highlight(GuiDashboardPanels panels)
        {
            this.panels = panels;
            this.drawBackground = findDrawBackground(panels.getClass());
        }

        private static Method findDrawBackground(Class<?> clazz)
        {
            while (clazz != null && clazz != Object.class)
            {
                try
                {
                    Method method = clazz.getDeclaredMethod("drawBackground",
                        GuiContext.class, int.class, int.class, int.class, int.class);

                    method.setAccessible(true);

                    return method;
                }
                catch (Exception e)
                {}

                clazz = clazz.getSuperclass();
            }

            return null;
        }

        public void draw(GuiContext context)
        {
            Area pa = this.panels.area;

            /* Фон панели: вызываем оригинальный drawBackground */
            try
            {
                if (this.drawBackground != null)
                {
                    this.drawBackground.invoke(this.panels, context, pa.x, pa.y, 20, pa.h);
                }
                else
                {
                    Gui.drawRect(pa.x, pa.y, pa.x + 20, pa.y + pa.h, 0xff111111);
                }
            }
            catch (Exception e)
            {
                Gui.drawRect(pa.x, pa.y, pa.x + 20, pa.y + pa.h, 0xff111111);
            }

        long now = System.nanoTime();
        float dt = Math.min((now - this.lastTime) / 1_000_000_000F, 0.25F);
        this.lastTime = now;

        int index = this.panels.panels.indexOf(this.panels.view.delegate);
        if (index < 0) return;

        Area area = this.panels.buttons.elements.get(index).area;
        float target = area.y - 2;

        int speedSetting = ModConfig.animDashboard != null ? ModConfig.animDashboard.get() : 5;
    
        if (speedSetting == 0) {
            this.currentY = target;
        } else {
        // Иначе анимируем. Умножаем базовую скорость (15) на настройку (0.1..1.0)
        // Например, 10 дает скорость 15, 5 дает 7.5, 1 дает 1.5
            float speed = 15F * (speedSetting / 10F);
        
            if (Float.isNaN(this.currentY)) {
                this.currentY = target;
            }
            this.currentY += (target - this.currentY) * (1F - (float) Math.exp(-speed * dt));
        }

        int top = Math.round(this.currentY);
        Gui.drawRect(area.x - 2, top, area.ex() + 2, top + area.h + 4,
           0xaa000000 + McLib.primaryColor.get());
        }
    }
}