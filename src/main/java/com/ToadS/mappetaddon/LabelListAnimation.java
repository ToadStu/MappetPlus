package com.ToadS.mappetaddon;

import java.util.List;
import java.util.function.Consumer;

import mchorse.mappet.client.gui.panels.GuiServerSettingsPanel;
import mchorse.mclib.client.gui.framework.elements.GuiElement;
import mchorse.mclib.client.gui.framework.elements.IGuiElement;
import mchorse.mclib.client.gui.framework.elements.list.GuiLabelListElement;
import mchorse.mclib.client.gui.mclib.GuiDashboardPanel;
import mchorse.mclib.client.gui.utils.resizers.Flex;
import mchorse.mclib.client.gui.utils.resizers.IResizer;
import mchorse.mclib.events.RegisterDashboardPanels;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Replaces GuiLabelListElement instances (Global triggers, Forge triggers, etc.)
 * with AnimatedLabelList so the selection bar slides smoothly.
 */
@SideOnly(Side.CLIENT)
public class LabelListAnimation
{
    @SubscribeEvent
    public void onRegisterPanels(RegisterDashboardPanels event)
    {
        for (GuiDashboardPanel panel : event.dashboard.panels.panels)
        {
            if (panel instanceof GuiServerSettingsPanel)
            {
                install((GuiServerSettingsPanel) panel);
            }
        }
    }

    private static void install(GuiServerSettingsPanel panel)
    {
        replaceList(panel.triggers, list -> panel.triggers = list);
        replaceList(panel.forgeTriggers, list -> panel.forgeTriggers = list);
    }

    private static void replaceList(GuiLabelListElement<String> old,
                                    Consumer<GuiLabelListElement<String>> assign)
    {
        if (old == null || old instanceof AnimatedLabelList)
        {
            return;
        }

        AnimatedLabelList<String> list = new AnimatedLabelList<>(Minecraft.getMinecraft(), old.callback);

        /* копируем настройки */
        list.background = old.background;
        list.color = old.color;
        list.multi = old.multi;
        list.sorting = old.sorting;
        list.contextMenu = old.contextMenu;
        list.keybinds = old.keybinds;

        /* копируем данные и выделение */
        list.setList(old.getList());
        list.current.clear();
        list.current.addAll(old.current);

        /* копируем скролл */
        list.scroll.scrollItemSize = old.scroll.scrollItemSize;
        list.scroll.scrollSize = old.scroll.scrollSize;
        list.scroll.scroll = old.scroll.scroll;
        list.scroll.direction = old.scroll.direction;
        list.scroll.scrollSpeed = old.scroll.scrollSpeed;
        list.scroll.cancelScrollEdge = old.scroll.cancelScrollEdge;
        list.scroll.copy(old.scroll);

        /* переносим layout */
        IResizer oldResizer = old.resizer();

        if (oldResizer instanceof Flex)
        {
            list.flex().link((Flex) oldResizer);
        }
        else if (oldResizer != null)
        {
            list.resizer(oldResizer);
        }
        else
        {
            GuiElement parent = old.getParent();

            if (parent != null)
            {
                list.flex().relative(parent).set(old.area.x - parent.area.x, old.area.y - parent.area.y, old.area.w, old.area.h);
            }
        }

        /* подмена в дереве GUI с сохранением порядка */
        GuiElement parent = old.getParent();

        if (parent != null)
        {
            List<IGuiElement> children = parent.getChildren();
            int index = children.indexOf(old);

            parent.remove(old);

            if (index >= 0)
            {
                children.add(index, list);
            }
            else
            {
                parent.add(list);
            }
        }

        assign.accept(list);
    }
}