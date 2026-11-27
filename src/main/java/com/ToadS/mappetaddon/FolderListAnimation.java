package com.ToadS.mappetaddon;

import mchorse.mappet.client.gui.panels.GuiMappetDashboardPanel;
import mchorse.mappet.client.gui.utils.GuiStringFolderList;
import mchorse.mappet.client.gui.utils.GuiStringFolderSearchListElement;
import mchorse.mclib.client.gui.mclib.GuiDashboardPanel;
import mchorse.mclib.events.RegisterDashboardPanels;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class FolderListAnimation
{
    @SubscribeEvent
    public void onRegisterPanels(RegisterDashboardPanels event)
    {
        for (GuiDashboardPanel panel : event.dashboard.panels.panels)
        {
            if (panel instanceof GuiMappetDashboardPanel)
            {
                install((GuiMappetDashboardPanel<?>) panel);
            }
        }
    }

    private static void install(final GuiMappetDashboardPanel<?> panel)
    {
        GuiStringFolderSearchListElement names = panel.names;
        GuiStringFolderList old = panel.namesList;

        if (names == null || old == null || old instanceof AnimatedFolderList)
        {
            return;
        }

        AnimatedFolderList list = new AnimatedFolderList(Minecraft.getMinecraft(), (l) -> panel.pickData(l.get(0)));

        /* та же раскладка, что в GuiSearchListElement */
        list.flex().relative(names).set(0, 20, 0, 0).w(1, 0).h(1, -20);

        /* переносим настройки старого списка */
        list.contextMenu = old.contextMenu;
        list.keybinds = old.keybinds;
        list.background = old.background;
        list.color = old.color;
        list.multi = old.multi;
        list.sorting = old.sorting;

        names.remove(old);
        names.add(list);

        names.list = list;
        panel.namesList = list;
    }
}