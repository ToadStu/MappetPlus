package com.ToadS.mappetaddon;

import mchorse.mclib.config.ConfigBuilder;
import mchorse.mclib.config.values.ValueBoolean;
import mchorse.mclib.config.values.ValueInt;
import mchorse.mclib.events.RegisterConfigEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

public class ModConfig {

    public static ValueBoolean enableAutocomplete;
    public static ValueInt animDashboard;
    public static ValueInt animFolderList;
    public static ValueInt animLabelList;

    /* Parameter Name Hints */
    public static ValueBoolean enableHints;
    public static ValueBoolean animateHints;
    public static ValueInt hintsTextColor;
    public static ValueInt hintsBackgroundColor;
    public static ValueInt hintsBackgroundOpacity;

    @SubscribeEvent
    public void onConfigRegister(RegisterConfigEvent event) {
        ConfigBuilder builder = event.createBuilder("mappetaddon");

        enableAutocomplete = builder.category("autocomplete")
            .getBoolean("enable_autocomplete", true);

        builder.category("animations");
        animDashboard = builder.getInt("animate_dashboard", 5, 0, 10);
        animFolderList = builder.getInt("animate_folder_list", 5, 0, 10);
        animLabelList = builder.getInt("animate_label_list", 5, 0, 10);

        builder.category("hints");
        enableHints = builder.getBoolean("enable_hints", true);
        animateHints = builder.getBoolean("animate_hints", true);
        hintsTextColor = colorValue(builder.getInt("hints_text_color", 0x90918B, 0, 0xFFFFFF));
        hintsBackgroundColor = colorValue(builder.getInt("hints_background_color", 0xFFFFFF, 0, 0xFFFFFF));
        hintsBackgroundOpacity = builder.getInt("hints_background_opacity", 20, 0, 100);
    }

    /**
     * Если в вашей версии McLib у ValueInt есть режим выбора цвета (метод color()),
     * включаем его, иначе значение останется обычным числом
     */
    private static ValueInt colorValue(ValueInt value) {
        try {
            value.getClass().getMethod("color").invoke(value);
        } catch (Throwable e) {
            /* нет такого метода - не страшно */
        }

        return value;
    }
}