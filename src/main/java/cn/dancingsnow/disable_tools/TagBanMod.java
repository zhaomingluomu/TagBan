package cn.dancingsnow.disable_tools;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Main mod class for TagBan.
 * TagBan 模组的主类。
 */
@Mod(TagBanMod.MODID)
public class TagBanMod {
    public static final String MODID = "tagban";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** All action types supported by TagBan. */
    public static final String[] ACTION_TYPES = {"BREAK", "ATTACK", "INTERACT", "USE", "ARMOR"};

    private static final AtomicReference<Map<String, List<Pattern>>> PATTERNS_REF =
            new AtomicReference<>(Collections.emptyMap());

    private static final AtomicReference<Map<String, Map<Item, Boolean>>> CACHES_REF =
            new AtomicReference<>(Collections.emptyMap());

    private static boolean clothConfigAvailable = false;

    public TagBanMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        ModLoadingContext.get().registerConfig(
                ModConfig.Type.COMMON,
                TagBanConfig.SPEC,
                "tagban.toml");

        modEventBus.addListener(this::onCommonSetup);
        modEventBus.addListener(this::onConfigReload);

        clothConfigAvailable = isModLoaded("cloth-config") || isModLoaded("cloth_config");
        LOGGER.info("[TagBan] Cloth Config detected: {}", clothConfigAvailable);

        if (FMLEnvironment.dist.isClient() && clothConfigAvailable) {
            modEventBus.addListener(this::onClientSetup);
        }
    }

    private void onCommonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            compilePatterns();
            LOGGER.info("[TagBan] Patterns compiled successfully. {} global blacklist entries.",
                    PATTERNS_REF.get()
                            .getOrDefault("GLOBAL_BLACK", Collections.emptyList())
                            .size());
        });
    }

    private void onConfigReload(final ModConfigEvent event) {
        if (event.getConfig().getSpec() != TagBanConfig.SPEC) {
            return;
        }

        compilePatterns();
        LOGGER.info("[TagBan] Configuration reloaded, patterns recompiled.");
    }

    private void onClientSetup(final net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            try {
                TagBanConfigScreenRegistrar.register();
                LOGGER.info("[TagBan] Config screen registered successfully.");
            } catch (Throwable e) {
                LOGGER.warn("[TagBan] Failed to register config screen", e);
                clothConfigAvailable = false;
            }
        });
    }

    /**
     * Compiles all pattern lists from config and atomically replaces both
     * the pattern snapshot and the action caches.
     * 从配置编译所有模式列表，并原子替换模式快照和缓存。
     */
    public static void compilePatterns() {
        Map<String, List<Pattern>> newPatterns = new ConcurrentHashMap<>();
        Map<String, Map<Item, Boolean>> newCaches = new ConcurrentHashMap<>();

        newPatterns.put("GLOBAL_WHITE",
                compileList(TagBanConfig.INSTANCE.globalWhitelist.get()));
        newPatterns.put("GLOBAL_BLACK",
                compileList(TagBanConfig.INSTANCE.globalBlacklist.get()));

        for (String type : ACTION_TYPES) {
            newPatterns.put(type + "_BLACK",
                    compileList(getConfigList(type, false)));
            newPatterns.put(type + "_WHITE",
                    compileList(getConfigList(type, true)));
            newCaches.put(type, new ConcurrentHashMap<>());
        }

        PATTERNS_REF.set(newPatterns);
        CACHES_REF.set(newCaches);
    }

    private static List<? extends String> getConfigList(String type, boolean isWhite) {
        TagBanConfig cfg = TagBanConfig.INSTANCE;

        switch (type) {
            case "BREAK":
                return isWhite ? cfg.breakWhitelist.get() : cfg.breakBlacklist.get();
            case "ATTACK":
                return isWhite ? cfg.attackWhitelist.get() : cfg.attackBlacklist.get();
            case "INTERACT":
                return isWhite ? cfg.interactWhitelist.get() : cfg.interactBlacklist.get();
            case "USE":
                return isWhite ? cfg.useWhitelist.get() : cfg.useBlacklist.get();
            case "ARMOR":
                return isWhite ? cfg.armorWhitelist.get() : cfg.armorBlacklist.get();
            default:
                return Collections.emptyList();
        }
    }

    private static List<Pattern> compileList(List<? extends String> list) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }

        List<Pattern> patterns = new ArrayList<>(list.size());

        for (String raw : list) {
            if (raw == null) {
                continue;
            }

            String regex = raw.trim();
            if (regex.isEmpty()) {
                continue;
            }

            try {
                patterns.add(Pattern.compile(regex, Pattern.CASE_INSENSITIVE));
            } catch (PatternSyntaxException e) {
                LOGGER.warn("[TagBan] Invalid regex pattern '{}': {}", raw, e.getMessage());
            }
        }

        return Collections.unmodifiableList(patterns);
    }

    /**
     * Checks if an item is banned for a given action type.
     * 类型白名单 > 全局白名单 > 全局黑名单 > 类型黑名单。
     */
    public static boolean check(Item item, String type) {
        if (item == null || type == null) {
            return false;
        }

        Map<Item, Boolean> cache = CACHES_REF.get().get(type);
        if (cache == null) {
            return false;
        }

        return cache.computeIfAbsent(item, i -> computeBanStatus(i, type));
    }

    /**
     * Calculates the ban status for one item and one action type.
     */
    private static boolean computeBanStatus(Item item, String type) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
        if (key == null) {
            return false;
        }

        String id = key.toString();

        if (matchAny(id, type + "_WHITE")) {
            return false;
        }
        if (matchAny(id, "GLOBAL_WHITE")) {
            return false;
        }
        if (matchAny(id, "GLOBAL_BLACK")) {
            return true;
        }

        return matchAny(id, type + "_BLACK");
    }

    /**
     * Returns all tooltip translation keys that explain why the item is banned.
     * Returns the global tooltip once when the global blacklist is the cause;
     * otherwise it returns action-specific tooltip keys.
     */
    static List<String> getTooltipKeys(Item item) {
        if (item == null) {
            return Collections.emptyList();
        }

        List<String> keys = new ArrayList<>();
        boolean globalAdded = false;

        for (String type : ACTION_TYPES) {
            if (!check(item, type)) {
                continue;
            }

            if (isGlobalBlacklistCause(item, type)) {
                if (!globalAdded) {
                    keys.add(getTooltipText("GLOBAL"));
                    globalAdded = true;
                }
            } else {
                keys.add(getTooltipText(type));
            }
        }

        return keys.isEmpty()
                ? Collections.emptyList()
                : Collections.unmodifiableList(keys);
    }

    /**
     * Determines whether the final ban for an action comes from the global blacklist.
     */
    private static boolean isGlobalBlacklistCause(Item item, String type) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
        if (key == null) {
            return false;
        }

        String id = key.toString();

        if (matchAny(id, type + "_WHITE")) {
            return false;
        }
        if (matchAny(id, "GLOBAL_WHITE")) {
            return false;
        }

        return matchAny(id, "GLOBAL_BLACK");
    }

    private static boolean matchAny(String id, String listKey) {
        List<Pattern> patterns = PATTERNS_REF.get().get(listKey);
        if (patterns == null || patterns.isEmpty()) {
            return false;
        }

        for (Pattern pattern : patterns) {
            if (pattern.matcher(id).matches()) {
                return true;
            }
        }

        return false;
    }

    public static String getTooltipText(String type) {
        TagBanConfig cfg = TagBanConfig.INSTANCE;

        switch (type) {
            case "GLOBAL":
                return cfg.globalTooltip.get();
            case "BREAK":
                return cfg.breakTooltip.get();
            case "ATTACK":
                return cfg.attackTooltip.get();
            case "INTERACT":
                return cfg.interactTooltip.get();
            case "USE":
                return cfg.useTooltip.get();
            case "ARMOR":
                return cfg.armorTooltip.get();
            default:
                return cfg.globalTooltip.get();
        }
    }

    public static boolean isModLoaded(String modId) {
        try {
            return ModList.get() != null && ModList.get().isLoaded(modId);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isClothConfigAvailable() {
        return clothConfigAvailable;
    }

    public static void reloadConfig() {
        compilePatterns();
        LOGGER.info("[TagBan] Configuration reloaded.");
    }
}
