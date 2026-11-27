package com.ToadS.mappetaddon;

import java.util.List;
import java.util.function.Consumer;

import mchorse.mclib.McLib;
import mchorse.mclib.client.gui.framework.elements.list.GuiLabelListElement;
import mchorse.mclib.client.gui.framework.elements.utils.GuiContext;
import mchorse.mclib.client.gui.utils.Label;
import mchorse.mclib.utils.ColorUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * GuiLabelListElement with smooth sliding selection highlight
 * (same animation style as AnimatedFolderList).
 */
@SideOnly(Side.CLIENT)
public class AnimatedLabelList<T> extends GuiLabelListElement<T>
{
    /* Скорость скольжения: больше число - быстрее */
    private static final float SPEED = 15F;

    private float currentY = Float.NaN;
    private float targetY;
    private boolean found;
    private boolean foundLast;
    private boolean inDrawList;
    private long lastTime = System.nanoTime();

    public AnimatedLabelList(Minecraft mc, Consumer<List<Label<T>>> callback)
    {
        super(mc, callback);
    }

    @Override
    public void drawList(GuiContext context)
    {
        long now = System.nanoTime();
        float dt = Math.min((now - this.lastTime) / 1_000_000_000F, 0.25F);
        this.lastTime = now;

        if (this.foundLast && !this.isHorizontal())
        {
            int speedSetting = ModConfig.animLabelList != null ? ModConfig.animLabelList.get() : 5;

            if (speedSetting == 0) {
                this.currentY = this.targetY; // Мгновенно
           } else {
                float speed = 15F * (speedSetting / 10F);
                if (Float.isNaN(this.currentY)) {
                    this.currentY = this.targetY;
                }
                this.currentY += (this.targetY - this.currentY) * (1F - (float) Math.exp(-speed * dt));
            }

            int y = this.scroll.y + Math.round(this.currentY) - this.scroll.scroll;
            Gui.drawRect(this.scroll.x, y, this.scroll.x + this.scroll.w, y + this.scroll.scrollItemSize,
               ColorUtils.HALF_BLACK + McLib.primaryColor.get());
        }
        else
        {
            this.currentY = Float.NaN;
        }

        this.found = false;
        this.inDrawList = true;
        super.drawList(context);
        this.inDrawList = false;
        this.foundLast = this.found;
    }

    @Override
    public void drawListElement(Label<T> element, int i, int x, int y, boolean hover, boolean selected)
    {
        if (this.isHorizontal())
        {
            super.drawListElement(element, i, x, y, hover, selected);

            return;
        }

        /* Статичную подсветку не рисуем, только запоминаем, где выбранная строка */
        if (selected && this.inDrawList)
        {
            this.found = true;
            this.targetY = y - this.scroll.y + this.scroll.scroll;
        }

        this.drawElementPart(element, i, x, y, hover, selected);
    }
}