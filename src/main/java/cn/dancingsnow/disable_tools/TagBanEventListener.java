package cn.dancingsnow.disable_tools;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEquipmentChangeEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Listens to Forge events to enforce the item bans.
 * 监听 Forge 事件，用于执行物品禁用逻辑。
 */
@Mod.EventBusSubscriber(modid = TagBanMod.MODID)
public class TagBanEventListener {

    private static final int MESSAGE_COOLDOWN = 20;

    /**
     * Track last message tick per player to enforce cooldown.
     * 记录每个玩家上次发送消息的 tick，用于冷却控制。
     */
    private static final Map<UUID, Integer> LAST_MESSAGE_TICK = new ConcurrentHashMap<>();

    /**
     * Adds warning tooltips to items if they are banned in any category.
     * 如果物品在任何分类中被禁用，则在物品提示栏中添加红色警告。
     *
     * Global blacklist bans are represented by one global message,
     * while action-specific bans keep their individual messages.
     * 全局黑名单统一显示一条全局提示，动作专属黑名单保留各自动作提示。
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;

        Item item = stack.getItem();
        List<String> keys = TagBanMod.getTooltipKeys(item);
        if (keys.isEmpty()) return;

        for (String key : keys) {
            event.getToolTip().add(
                    Component.translatable(key).withStyle(ChatFormatting.RED));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        Player player = event.getPlayer();
        if (player == null || player.level().isClientSide) return;

        if (TagBanMod.check(player.getMainHandItem().getItem(), "BREAK")) {
            event.setCanceled(true);
            sendBanMessage(player, "BREAK");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide) return;

        if (TagBanMod.check(player.getMainHandItem().getItem(), "ATTACK")) {
            event.setCanceled(true);
            sendBanMessage(player, "ATTACK");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteractBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide) return;

        if (TagBanMod.check(event.getItemStack().getItem(), "INTERACT")) {
            event.setCanceled(true);
            sendBanMessage(player, "INTERACT");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide) return;

        // Allow interactions with merchants and villagers.
        // 允许与商人和村民交互。
        if (event.getTarget() != null && isMerchantEntity(event.getTarget())) {
            return;
        }

        if (TagBanMod.check(event.getItemStack().getItem(), "INTERACT")) {
            event.setCanceled(true);
            sendBanMessage(player, "INTERACT");
        }
    }

    /**
     * Prevents right-clicking items if banned for USE or ARMOR.
     * 此处理器在客户端和服务端都会执行，以阻止客户端穿戴预测并确保服务器真正拦截。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUse(PlayerInteractEvent.RightClickItem event) {
        Player player = event.getEntity();
        if (player == null) return;

        Item item = event.getItemStack().getItem();
        String type = null;

        if (TagBanMod.check(item, "USE")) {
            type = "USE";
        } else if (TagBanMod.check(item, "ARMOR")) {
            type = "ARMOR";
        }

        if (type == null) return;

        event.setCanceled(true);

        if (!player.level().isClientSide) {
            sendBanMessage(player, type);
        }
    }

    /**
     * Catches armor equipping that bypasses RightClickItem cancellation.
     * 捕获绕过 RightClickItem 取消的盔甲穿戴。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.level().isClientSide) return;

        EquipmentSlot slot = event.getSlot();
        if (slot.getType() != EquipmentSlot.Type.ARMOR) return;

        ItemStack to = event.getTo();
        if (to.isEmpty() || !TagBanMod.check(to.getItem(), "ARMOR")) return;

        ItemStack copy = to.copy();
        player.setItemSlot(slot, ItemStack.EMPTY);

        if (!player.getInventory().add(copy)) {
            player.drop(copy, false);
        }

        sendBanMessage(player, "ARMOR");
    }

    /**
     * Fallback armor check every 20 ticks.
     * 后备盔甲检查，每 20 tick 执行一次。
     */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player player = event.player;
        if (player == null || player.level().isClientSide) return;
        if (player.tickCount % 20 != 0) return;

        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() != EquipmentSlot.Type.ARMOR) continue;

            ItemStack armor = player.getItemBySlot(slot);
            if (armor.isEmpty() || !TagBanMod.check(armor.getItem(), "ARMOR")) continue;

            ItemStack copy = armor.copy();
            player.setItemSlot(slot, ItemStack.EMPTY);

            if (!player.getInventory().add(copy)) {
                player.drop(copy, false);
            }

            sendBanMessage(player, "ARMOR");
        }
    }

    /**
     * Prevents LAST_MESSAGE_TICK from growing forever on long-running servers.
     * 防止长时间运行服务器中的冷却表无限累积玩家 UUID。
     */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_MESSAGE_TICK.remove(event.getEntity().getUUID());
    }

    private static boolean isMerchantEntity(net.minecraft.world.entity.Entity entity) {
        return entity instanceof net.minecraft.world.item.trading.Merchant;
    }

    private static void sendBanMessage(Player player, String type) {
        if (player == null || player.level().isClientSide) return;

        int lastTick = LAST_MESSAGE_TICK.getOrDefault(
                player.getUUID(), -MESSAGE_COOLDOWN);

        if (player.tickCount - lastTick < MESSAGE_COOLDOWN) {
            return;
        }

        LAST_MESSAGE_TICK.put(player.getUUID(), player.tickCount);

        try {
            player.displayClientMessage(
                    Component.translatable(TagBanMod.getTooltipText(type))
                            .withStyle(ChatFormatting.RED),
                    true);
        } catch (Exception e) {
            TagBanMod.LOGGER.debug("[TagBan] Failed to send ban message", e);
        }
    }
}
