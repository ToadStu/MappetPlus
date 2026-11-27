package com.ToadS.mappetaddon;

import mchorse.mclib.McLib;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import mchorse.mclib.client.gui.mclib.GuiDashboardPanels;
import mchorse.mclib.client.gui.utils.Area;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;

public class AnimatedDashboardPanels extends GuiDashboardPanels
{
    private float currentY = Float.NaN;
    private long lastTime = System.nanoTime();

    public AnimatedDashboardPanels(Minecraft mc)
    {
        super(mc);
    }

    @Override
    protected void drawOverlay(GuiContext context)
    {
        /* фон панели (как в оригинале для Direction.LEFT) */
        this.drawBackground(context, this.area.x, this.area.y, 20, this.area.h);

        long now = System.nanoTime();
        float dt = (now - this.lastTime) / 1_000_000_000F;
        this.lastTime = now;

        for (int i = 0, c = this.panels.size(); i < c; i++)
        {
            if (this.view.delegate == this.panels.get(i))
            {
                Area area = this.buttons.elements.get(i).area;
                float target = area.y - 2;

                if (Float.isNaN(this.currentY))
                {
                    this.currentY = target;
                }

                /* плавное приближение, не зависит от FPS; 15 - скорость */
                this.currentY += (target - this.currentY) * (1 - (float) Math.exp(-15 * dt));

                int top = Math.round(this.currentY);

                Gui.drawRect(area.x - 2, top, area.ex() + 2, top + area.h + 4,
                    0xaa000000 + McLib.primaryColor.get());
            }
        }
    }
}