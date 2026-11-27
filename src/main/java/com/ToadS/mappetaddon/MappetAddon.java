package com.ToadS.mappetaddon;

import mchorse.mclib.McLib;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.Mod.EventHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.common.MinecraftForge;

@Mod(modid = "mappetaddon", name = "Mappet+", version = "testbuild",
     dependencies = "required-after:mappet", useMetadata = true)
public class MappetAddon {
    
    @EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        McLib.EVENT_BUS.register(new ModConfig());
    }

    @EventHandler
    public void init(FMLInitializationEvent event) {
        System.out.println("Mappet Addon loaded!");

        if (event.getSide() == Side.CLIENT) {
            McLib.EVENT_BUS.register(new DashboardAnimation());
            McLib.EVENT_BUS.register(new ScriptAutocomplete());
            McLib.EVENT_BUS.register(new FolderListAnimation());
            McLib.EVENT_BUS.register(new LabelListAnimation());

            SidebarWidthManager widths = new SidebarWidthManager();
            ScriptHistory history = new ScriptHistory();
            McLib.EVENT_BUS.register(widths);
            McLib.EVENT_BUS.register(history);
            MinecraftForge.EVENT_BUS.register(history);

            MinecraftForge.EVENT_BUS.register(new StatesTargetDropdown());
        }
    }
}