package cn.dancingsnow.disable_tools;

import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Configuration screen for TagBan mod using Cloth Config API.
 * This class is only loaded when Cloth Config is confirmed available.
 *
 * 使用 Cloth Config API 的配置界面类。
 * 此类仅在确认 Cloth Config 可用时加载。
 */
@OnlyIn(Dist.CLIENT)
public class TagBanConfigScreen {

    /**
     * Creates and returns the configuration screen.
     * 创建并返回配置界面。
     */
    public static Screen create(Screen parent) {
        try {
            return buildScreen(parent);
        } catch (Throwable e) {
            TagBanMod.LOGGER.warn("[TagBan] Failed to create config screen", e);
            return parent;
        }
    }

    /**
     * Actually builds the Cloth Config screen.
     * 实际构建 Cloth Config 界面。
     */
    private static Screen buildScreen(Screen parent) {
        ConfigBuilder builder = ConfigBuilder.create()
                .setParentScreen(parent)
                .setTitle(Component.translatable("title.tagban.config"))
                .setSavingRunnable(() -> {
                    TagBanConfig.SPEC.save();
                    TagBanMod.reloadConfig();
                });

        ConfigEntryBuilder eb = builder.entryBuilder();
        ConfigCategory general = builder.getOrCreateCategory(
                Component.translatable("category.tagban.general"));

        addListEntry(general, eb, "config.tagban.global_black",
                TagBanConfig.INSTANCE.globalBlacklist, TagBanConfig.DEFAULT_GLOBAL_BLACK);
        addListEntry(general, eb, "config.tagban.global_white",
                TagBanConfig.INSTANCE.globalWhitelist, TagBanConfig.DEFAULT_EMPTY_LIST);
        addTextEntry(general, eb, "config.tagban.tt_global",
                TagBanConfig.INSTANCE.globalTooltip, TagBanConfig.DEF_G_TT);

        String[] types = {"break", "attack", "interact", "use", "armor"};
        for (String type : types) {
            general.addEntry(eb.startTextDescription(
                    Component.translatable("config.tagban.divider." + type)).build());

            addListEntry(general, eb, "config.tagban." + type + "_b",
                    getConfigValue(type, false), TagBanConfig.DEFAULT_EMPTY_LIST);
            addListEntry(general, eb, "config.tagban." + type + "_w",
                    getConfigValue(type, true), TagBanConfig.DEFAULT_EMPTY_LIST);

            addTextEntry(general, eb, "config.tagban.tt_" + type,
                    getTooltipValue(type), getDefaultTooltip(type));
        }

        return builder.build();
    }

    /**
     * Helper to add a string list entry to a category.
     * 辅助方法：向分类添加一个字符串列表条目。
     */
    private static void addListEntry(
            ConfigCategory category,
            ConfigEntryBuilder entryBuilder,
            String key,
            ForgeConfigSpec.ConfigValue<List<? extends String>> value,
            List<String> defaultValue) {

        List<? extends String> current = value.get();
        List<String> editableValue = current == null
                ? new ArrayList<>()
                : new ArrayList<>(current);

        category.addEntry(entryBuilder.startStrList(
                        Component.translatable(key),
                        editableValue)
                .setDefaultValue(new ArrayList<>(defaultValue))
                .setSaveConsumer(value::set)
                .build());
    }

    /**
     * Helper to add a text field entry to a category.
     * 辅助方法：向分类添加一个文本字段条目。
     */
    private static void addTextEntry(
            ConfigCategory category,
            ConfigEntryBuilder entryBuilder,
            String key,
            ForgeConfigSpec.ConfigValue<String> value,
            String defaultValue) {

        String current = value.get();
        if (current == null) {
            current = defaultValue;
        }

        category.addEntry(entryBuilder.startTextField(
                        Component.translatable(key),
                        current)
                .setDefaultValue(defaultValue)
                .setSaveConsumer(value::set)
                .build());
    }

    /**
     * Retrieves the ConfigValue for the given type and whether it's whitelist.
     * 根据类型和是否白名单获取对应的配置值。
     */
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> getConfigValue(String type, boolean whitelist) {
        TagBanConfig cfg = TagBanConfig.INSTANCE;

        switch (type) {
            case "break":
                return whitelist ? cfg.breakWhitelist : cfg.breakBlacklist;
            case "attack":
                return whitelist ? cfg.attackWhitelist : cfg.attackBlacklist;
            case "interact":
                return whitelist ? cfg.interactWhitelist : cfg.interactBlacklist;
            case "use":
                return whitelist ? cfg.useWhitelist : cfg.useBlacklist;
            default:
                return whitelist ? cfg.armorWhitelist : cfg.armorBlacklist;
        }
    }

    /**
     * Retrieves the tooltip ConfigValue for the given type.
     * 获取给定类型的提示文本配置值。
     */
    private static ForgeConfigSpec.ConfigValue<String> getTooltipValue(String type) {
        TagBanConfig cfg = TagBanConfig.INSTANCE;

        switch (type) {
            case "break":
                return cfg.breakTooltip;
            case "attack":
                return cfg.attackTooltip;
            case "interact":
                return cfg.interactTooltip;
            case "use":
                return cfg.useTooltip;
            default:
                return cfg.armorTooltip;
        }
    }

    /**
     * Returns the default tooltip translation key for the given type.
     * 返回给定类型的默认提示文本本地化键。
     */
    private static String getDefaultTooltip(String type) {
        switch (type) {
            case "break":
                return TagBanConfig.DEF_BREAK_TT;
            case "attack":
                return TagBanConfig.DEF_ATTACK_TT;
            case "interact":
                return TagBanConfig.DEF_INTERACT_TT;
            case "use":
                return TagBanConfig.DEF_USE_TT;
            default:
                return TagBanConfig.DEF_ARMOR_TT;
        }
    }
}
