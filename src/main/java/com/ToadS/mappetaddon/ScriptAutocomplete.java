package com.ToadS.mappetaddon;

import mchorse.mappet.client.gui.panels.GuiScriptPanel;
import mchorse.mappet.client.gui.scripts.GuiTextEditor;
import mchorse.mclib.client.gui.framework.elements.GuiElement;
import mchorse.mclib.client.gui.mclib.GuiDashboardPanel;
import mchorse.mclib.events.RegisterDashboardPanels;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ScriptAutocomplete
{
    @SubscribeEvent
    public void onRegisterPanels(RegisterDashboardPanels event)
    {
        for (GuiDashboardPanel panel : event.dashboard.panels.panels)
        {
            if (panel instanceof GuiScriptPanel)
            {
                install((GuiScriptPanel) panel);
            }
        }
    }

    private static void install(GuiScriptPanel panel)
    {
        GuiTextEditor old = panel.code;
        GuiElement parent = old.getParent();

        if (parent == null || old instanceof AutocompleteEditor)
        {
            return;
        }

        AutocompleteEditor editor = new AutocompleteEditor(Minecraft.getMinecraft());

        /* переносим настройки старого редактора */
        editor.background();
        editor.contextMenu = old.contextMenu;
        editor.keybinds = old.keybinds;
        editor.setText(old.getText());
        editor.setVisible(old.isVisible());
        editor.flex().relative(parent).wh(1F, 1F);

        parent.remove(old);
        parent.add(editor);

        panel.code = editor;
    }
}