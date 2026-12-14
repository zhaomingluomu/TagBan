// TagBanEventListener.java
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
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Listens to Forge events to enforce the item bans.
 * 监听 Forge 事件，用于执行物品禁用逻辑。
 */
@Mod.EventBusSubscriber(modid = TagBanMod.MODID)
public class TagBanEventListener {

    // Cooldown to prevent chat spam (in ticks)
    // 冷却时间，防止聊天刷屏（以刻为单位）
    private static final int MESSAGE_COOLDOWN = 20;

    // Track last message tick per player to enforce cooldown
    // 记录每个玩家上次发送消息的 tick，用于冷却控制
    private static final Map<UUID, Integer> LAST_MESSAGE_TICK = new ConcurrentHashMap<>();

    /**
     * Adds warning tooltips to items if they are banned in any category.
     * 如果物品在任何分类中被禁用，则在物品提示栏中添加红色警告。
     *
     * Now collects all reasons first, then appends a single consolidated tooltip
     * line to avoid duplicate lines for globally banned items.
     *
     * 现在先收集所有原因，然后追加一条合并的提示行，
     * 避免全局禁用物品显示多行重复提示。
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        Item item = stack.getItem();

        // Collect all ban reasons for this item
        // 收集该物品的所有禁用原因
        java.util.List<String> reasons = new java.util.ArrayList<>();
        for (String type : TagBanMod.ACTION_TYPES) {
            if (TagBanMod.check(item, type)) {
                reasons.add(type);
            }
        }
        if (reasons.isEmpty()) return;

        // Build a single tooltip line with all applicable reasons
        // 构建一条包含所有适用原因的提示行
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < reasons.size(); i++) {
            if (i > 0) sb.append(", ");
            String key = TagBanMod.getTooltipText(reasons.get(i));
            sb.append(Component.translatable(key).getString());
        }

        // Add at the end of tooltip list to avoid index issues
        // 添加到提示列表末尾，避免索引越界问题
        event.getToolTip().add(
                Component.literal(sb.toString()).withStyle(ChatFormatting.RED));
    }

    /**
     * Prevents block breaking if the held item is banned for 'BREAK'.
     * Server-side only to avoid duplicate processing.
     *
     * 如果手持物品被禁止破坏，则取消方块破坏事件。
     * 仅在服务端处理，避免重复执行。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        Player player = event.getPlayer();
        if (player == null || player.level().isClientSide) return;

        if (TagBanMod.check(player.getMainHandItem().getItem(), "BREAK")) {
            event.setCanceled(true);
            sendBanMessage(player, "BREAK");
        }
    }

    /**
     * Prevents attacking entities if the held item is banned for 'ATTACK'.
     * Server-side only.
     *
     * 如果手持物品被禁止攻击，则取消攻击实体事件。仅在服务端处理。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide) return;

        if (TagBanMod.check(player.getMainHandItem().getItem(), "ATTACK")) {
            event.setCanceled(true);
            sendBanMessage(player, "ATTACK");
        }
    }

    /**
     * Prevents right-clicking blocks if the item is banned for 'INTERACT'.
     * Server-side only.
     *
     * 如果物品被禁止交互，则取消右键点击方块事件。仅在服务端处理。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteractBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() == null || event.getEntity().level().isClientSide) return;

        if (TagBanMod.check(event.getItemStack().getItem(), "INTERACT")) {
            event.setCanceled(true);
            sendBanMessage(event.getEntity(), "INTERACT");
        }
    }

    /**
     * Prevents right-clicking entities if banned for 'INTERACT'.
     * Skips merchants/villagers to allow trading.
     * Server-side only.
     *
     * 拦截实体交互。跳过商人/村民以允许交易。仅在服务端处理。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity() == null || event.getEntity().level().isClientSide) return;

        // Allow interactions with merchants and villagers
        // 允许与商人和村民的交互
        if (event.getTarget() != null && isMerchantEntity(event.getTarget())) {
            return;
        }

        if (TagBanMod.check(event.getItemStack().getItem(), "INTERACT")) {
            event.setCanceled(true);
            sendBanMessage(event.getEntity(), "INTERACT");
        }
    }

    /**
     * Prevents right-clicking items if banned for 'USE' or 'ARMOR'.
     *
     * IMPORTANT: This handler runs on BOTH client and server.
     * Cancelling on the client prevents the local prediction from equipping
     * the armor, which keeps the visual state in sync. Cancelling on the
     * server actually enforces the ban. The chat message is only sent
     * server-side to avoid duplication.
     *
     * 如果物品被禁止使用或作为盔甲，则取消右键点击物品事件。
     *
     * 重要：此处理器在客户端和服务端都会执行。
     * 在客户端取消可以阻止本地预测穿戴盔甲，从而保持视觉状态同步；
     * 在服务端取消则真正执行拦截。消息仅在服务端发送，避免重复。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUse(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() == null) return;

        Item item = event.getItemStack().getItem();
        String type = null;

        if (TagBanMod.check(item, "USE")) {
            type = "USE";
        } else if (TagBanMod.check(item, "ARMOR")) {
            type = "ARMOR";
        }

        if (type != null) {
            // Cancel on both sides to keep client prediction and server state in sync.
            // 在两侧都取消，保持客户端预测与服务端状态同步。
            event.setCanceled(true);

            // Only send the actionbar message on the server side.
            // 仅在服务端发送 actionbar 消息。
            if (!event.getEntity().level().isClientSide) {
                sendBanMessage(event.getEntity(), type);
            }
        }
    }

    /**
     * Catches armor equipping that bypasses RightClickItem cancellation.
     * Fires on server side whenever equipment changes. If the newly equipped
     * item is banned for ARMOR, it is immediately removed and returned to
     * the player's inventory (or dropped).
     *
     * 捕获绕过 RightClickItem 取消的盔甲穿戴。
     * 当装备变化时在服务端触发。如果新装备的物品被 ARMOR 禁止，
     * 则立即移除并返还到玩家背包（或丢弃）。
     *
     * This event is NOT cancelable, so we react after the fact.
     * 此事件不可取消，因此我们在之后进行反应。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.level().isClientSide) return;

        EquipmentSlot slot = event.getSlot();
        if (slot.getType() != EquipmentSlot.Type.ARMOR) return;

        ItemStack to = event.getTo();
        if (to.isEmpty()) return;

        if (TagBanMod.check(to.getItem(), "ARMOR")) {
            // Force unequip: clear the slot and return the item
            // 强制卸下：清空槽位并返还物品
            ItemStack copy = to.copy();
            player.setItemSlot(slot, ItemStack.EMPTY);

            // Try to add to inventory, drop if full
            // 尝试放入背包，满了则丢在地上
            if (!player.getInventory().add(copy)) {
                player.drop(copy, false);
            }

            sendBanMessage(player, "ARMOR");
        }
    }

    /**
     * Armor ticking logic as a fallback to force unequip banned items.
     * Runs server-side only, every 20 ticks.
     * 盔甲刻逻辑：作为后备手段，强制卸下被禁用的盔甲物品。
     * 仅服务端运行，每20刻一次。
     */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player == null || event.player.level().isClientSide) return;
        if (event.player.tickCount % 20 != 0) return;

        Player player = event.player;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() == EquipmentSlot.Type.ARMOR) {
                ItemStack armor = player.getItemBySlot(slot);
                if (!armor.isEmpty() && TagBanMod.check(armor.getItem(), "ARMOR")) {
                    // Try to add to inventory, if full then drop on ground
                    // 尝试放入背包，如果满了则丢在地上
                    ItemStack copy = armor.copy();
                    player.setItemSlot(slot, ItemStack.EMPTY);
                    if (!player.getInventory().add(copy)) {
                        player.drop(copy, false);
                    }
                    sendBanMessage(player, "ARMOR");
                }
            }
        }
    }

    /**
     * Checks if an entity is a merchant type (villager, wandering trader, etc.)
     * Uses instanceof checks that are safe across MC versions.
     *
     * AbstractVillager already implements Merchant, so only one check needed.
     *
     * 检查实体是否为商人类型（村民、流浪商人等）。
     * AbstractVillager 已实现 Merchant 接口，只需一次判断。
     */
    private static boolean isMerchantEntity(net.minecraft.world.entity.Entity entity) {
        return entity instanceof net.minecraft.world.item.trading.Merchant;
    }

    /**
     * Sends a ban message to the player with rate limiting.
     * 向玩家发送禁用消息（带频率限制）。
     *
     * The cooldown prevents actionbar message spam during rapid
     * attack/right-click events.
     *
     * 冷却机制防止快速攻击/右键时 actionbar 消息刷屏。
     */
    private static void sendBanMessage(Player player, String type) {
        if (player == null || player.level().isClientSide) return;

        // Rate limiting
        // 频率限制
        int lastTick = LAST_MESSAGE_TICK.getOrDefault(player.getUUID(), -MESSAGE_COOLDOWN);
        if (player.tickCount - lastTick < MESSAGE_COOLDOWN) return;

        LAST_MESSAGE_TICK.put(player.getUUID(), player.tickCount);

        try {
            player.displayClientMessage(
                    Component.translatable(TagBanMod.getTooltipText(type))
                            .withStyle(ChatFormatting.RED),
                    true);
        } catch (Exception e) {
            // Silently ignore message send failures
            // 静默忽略消息发送失败
        }
    }
}