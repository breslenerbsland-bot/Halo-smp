package com.farod.halopvp;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.*;

public final class HaloPvP extends JavaPlugin implements Listener {
    private NamespacedKey haloKey;
    private final Map<UUID, org.bukkit.entity.ItemDisplay> haloDisplays = new HashMap<>();
    private final Map<UUID, Halo> displayedTypes = new HashMap<>();
    private int visualTick;
    private NamespacedKey announcedKey;
    private final Map<UUID, Set<PotionEffectType>> managedEffects = new HashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();

    private enum Halo {
        SPEED("speed", "Speed Halo", Color.AQUA, "Speed II", "Passive: Speed II"),
        STRENGTH("strength", "Strength Halo", Color.RED, "Strength I", "Passive: Strength I"),
        TANK("tank", "Tank Halo", Color.GRAY, "Resistance + Health Boost", "Passive: Resistance I and Health Boost I"),
        FIRE("fire", "Fire Halo", Color.fromRGB(255, 130, 20), "Fire Resistance", "Passive: Fire Resistance"),
        JUMP("jump", "Jump Halo", Color.LIME, "Jump Boost II", "Passive: Jump Boost II"),
        VAMPIRE("vampire", "Vampire Halo", Color.PURPLE, "Vampiric Touch", "On hit: restore a little health"),
        PHANTOM("phantom", "Phantom Halo", Color.NAVY, "Phantom Dash", "Right-click: dash forward"),
        INVISIBILITY("invisibility", "Invisibility Halo", Color.FUCHSIA, "Veil", "Right-click: brief invisibility"),
        GUARDIAN("guardian", "Guardian Halo", Color.YELLOW, "Guardian Shield", "Right-click: brief resistance; passive absorption");

        final String id, display, ability, lore;
        final Color color;
        Halo(String id, String display, Color color, String ability, String lore) {
            this.id = id; this.display = display; this.color = color; this.ability = ability; this.lore = lore;
        }
        static Halo byId(String id) {
            for (Halo halo : values()) if (halo.id.equalsIgnoreCase(id)) return halo;
            return null;
        }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        haloKey = new NamespacedKey(this, "halo_type");
        announcedKey = new NamespacedKey(this, "halo_obtain_announced");
        Bukkit.getPluginManager().registerEvents(this, this);
        registerHaloRecipes();
        Objects.requireNonNull(getCommand("halo")).setTabCompleter(this::tabComplete);
        Bukkit.getScheduler().runTaskTimer(this, this::refreshAll, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, this::refreshVisuals, 1L, 1L);
        getLogger().info("HaloPvP enabled. Use /halo list.");
    }

    @Override public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) clearManagedEffects(player);
        haloDisplays.values().forEach(org.bukkit.entity.Entity::remove);
        haloDisplays.clear();
        displayedTypes.clear();
        managedEffects.clear();
        cooldowns.clear();
    }

    private void registerHaloRecipes() {
        for (Halo halo : Halo.values()) {
            org.bukkit.potion.PotionType type = switch (halo) {
                case SPEED -> org.bukkit.potion.PotionType.SWIFTNESS;
                case STRENGTH -> org.bukkit.potion.PotionType.STRENGTH;
                case TANK -> org.bukkit.potion.PotionType.TURTLE_MASTER;
                case FIRE -> org.bukkit.potion.PotionType.FIRE_RESISTANCE;
                case JUMP -> org.bukkit.potion.PotionType.LEAPING;
                case VAMPIRE -> org.bukkit.potion.PotionType.HEALING;
                case PHANTOM -> org.bukkit.potion.PotionType.SLOW_FALLING;
                case INVISIBILITY -> org.bukkit.potion.PotionType.INVISIBILITY;
                case GUARDIAN -> org.bukkit.potion.PotionType.REGENERATION;
            };
            ItemStack potion = new ItemStack(Material.POTION);
            var meta = (org.bukkit.inventory.meta.PotionMeta) potion.getItemMeta();
            meta.setBasePotionType(type);
            potion.setItemMeta(meta);
            NamespacedKey key = new NamespacedKey(this, halo.id + "_halo");
            Bukkit.removeRecipe(key);
            var recipe = new org.bukkit.inventory.ShapedRecipe(key, createHalo(halo));
            recipe.shape("NHN", "PSP", "NDN");
            recipe.setIngredient('N', Material.NETHERITE_INGOT);
            recipe.setIngredient('H', Material.HEAVY_CORE);
            recipe.setIngredient('S', Material.NETHER_STAR);
            recipe.setIngredient('D', Material.DIAMOND_HELMET);
            recipe.setIngredient('P', new org.bukkit.inventory.RecipeChoice.ExactChoice(potion));
            Bukkit.addRecipe(recipe);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHaloCraft(org.bukkit.event.inventory.CraftItemEvent event) {
        Halo halo = getHalo(event.getRecipe().getResult());
        if (halo == null || !(event.getWhoClicked() instanceof Player player)) return;
        if (event.isShiftClick() || event.getClick() != org.bukkit.event.inventory.ClickType.LEFT ||
                (event.getCursor() != null && !event.getCursor().getType().isAir())) {
            event.setCancelled(true);
            player.sendMessage("Craft halos with a normal left click and an empty cursor.");
            return;
        }
        for (ItemStack item : player.getInventory().getContents()) {
            if (getHalo(item) != null) {
                event.setCancelled(true);
                player.sendMessage("You already have a halo!");
                return;
            }
        }
        Bukkit.getScheduler().runTask(this, () -> {
            ItemStack cursor = player.getItemOnCursor();
            if (getHalo(cursor) != halo) return;
            var meta = cursor.getItemMeta();
            meta.getPersistentDataContainer().set(announcedKey, PersistentDataType.BYTE, (byte) 1);
            cursor.setItemMeta(meta);
            player.setItemOnCursor(cursor);
            announceObtained(player, halo);
        });
    }

    private ItemStack createHalo(Halo halo) {
        ItemStack item = new ItemStack(Material.LEATHER_HELMET);
        LeatherArmorMeta meta = (LeatherArmorMeta) item.getItemMeta();
        meta.setColor(halo.color);
        meta.setDisplayName(ChatColor.GOLD + "✦ " + ChatColor.WHITE + halo.display + ChatColor.GOLD + " ✦");
        meta.setLore(List.of(ChatColor.GRAY + halo.ability, ChatColor.YELLOW + halo.lore,
                ChatColor.DARK_GRAY + "Wear in your helmet slot to activate"));
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        meta.getPersistentDataContainer().set(haloKey, PersistentDataType.STRING, halo.id);
        meta.setCustomModelData(1001 + halo.ordinal());
        styleHalo(meta, halo);
        item.setItemMeta(meta);
        return item;
    }

    private void styleHalo(org.bukkit.inventory.meta.ItemMeta meta, Halo halo) {
        meta.setItemModel(new NamespacedKey("halopvp", halo.id));
        var equipment = meta.getEquippable();
        equipment.setModel(new NamespacedKey("halopvp", "hidden"));
        meta.setEquippable(equipment);
    }

    private void removeVisual(UUID id) {
        var display = haloDisplays.remove(id);
        if (display != null) display.remove();
        displayedTypes.remove(id);
    }

    private void refreshVisuals() {
        visualTick++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            var inv = player.getInventory();
            for (int slot = 0; slot < inv.getSize(); slot++) {
                ItemStack item = inv.getItem(slot);
                Halo type = getHalo(item);
                if (type == null) continue;
                var meta = item.getItemMeta();
                if (!new NamespacedKey("halopvp", type.id).equals(meta.getItemModel())) {
                    styleHalo(meta, type);
                    item.setItemMeta(meta);
                    inv.setItem(slot, item);
                }
            }
            Halo halo = getHalo(inv.getHelmet());
            if (halo == null || player.isDead() || player.isInvisible() || player.hasPotionEffect(PotionEffectType.INVISIBILITY) || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
                removeVisual(id); continue;
            }
            var location = player.getEyeLocation().add(0, 0.43 + 0.035 * Math.sin(visualTick * 0.12), 0);
            location.setYaw((visualTick * 2f) % 360f);
            location.setPitch(0);
            var display = haloDisplays.get(id);
            if (display == null || !display.isValid() || display.getWorld() != player.getWorld() || displayedTypes.get(id) != halo) {
                removeVisual(id);
                display = player.getWorld().spawn(location, org.bukkit.entity.ItemDisplay.class, entity -> {
                    entity.setPersistent(false);
                    entity.setInvulnerable(true);
                    entity.setTeleportDuration(1);
                    entity.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
                    entity.setItemDisplayTransform(org.bukkit.entity.ItemDisplay.ItemDisplayTransform.FIXED);
                    ItemStack visual = new ItemStack(Material.PAPER);
                    var meta = visual.getItemMeta();
                    meta.setItemModel(new NamespacedKey("halopvp", halo.id + "_ring"));
                    visual.setItemMeta(meta);
                    entity.setItemStack(visual);
                });
                haloDisplays.put(id, display);
                displayedTypes.put(id, halo);
                player.hideEntity(this, display);
            } else display.teleport(location);
        }
    }

    private Halo getHalo(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(haloKey, PersistentDataType.STRING);
        return id == null ? null : Halo.byId(id);
    }

    private void refreshAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Halo halo = getHalo(player.getInventory().getHelmet());
            Set<PotionEffectType> wanted = new HashSet<>();
            if (halo != null) {
                switch (halo) {
                    case SPEED -> { apply(player, PotionEffectType.SPEED, 1); wanted.add(PotionEffectType.SPEED); }
                    case STRENGTH -> { apply(player, PotionEffectType.STRENGTH, 0); wanted.add(PotionEffectType.STRENGTH); }
                    case TANK -> {
                        apply(player, PotionEffectType.RESISTANCE, 0); apply(player, PotionEffectType.HEALTH_BOOST, 0);
                        wanted.add(PotionEffectType.RESISTANCE); wanted.add(PotionEffectType.HEALTH_BOOST);
                    }
                    case FIRE -> { apply(player, PotionEffectType.FIRE_RESISTANCE, 0); wanted.add(PotionEffectType.FIRE_RESISTANCE); }
                    case JUMP -> { apply(player, PotionEffectType.JUMP_BOOST, 1); wanted.add(PotionEffectType.JUMP_BOOST); }
                    case GUARDIAN -> { apply(player, PotionEffectType.ABSORPTION, 0); wanted.add(PotionEffectType.ABSORPTION); }
                    default -> { }
                }
            }
            Set<PotionEffectType> previous = managedEffects.getOrDefault(player.getUniqueId(), Set.of());
            for (PotionEffectType type : previous) if (!wanted.contains(type)) player.removePotionEffect(type);
            if (wanted.isEmpty()) managedEffects.remove(player.getUniqueId());
            else managedEffects.put(player.getUniqueId(), wanted);
        }
    }

    private void apply(Player player, PotionEffectType type, int amplifier) {
        player.addPotionEffect(new PotionEffect(type, 60, amplifier, true, false, true));
    }

    private void clearManagedEffects(Player player) {
        for (PotionEffectType type : managedEffects.getOrDefault(player.getUniqueId(), Set.of())) player.removePotionEffect(type);
        managedEffects.remove(player.getUniqueId());
    }

    private void announceObtained(Player player, Halo halo) {
        String template = getConfig().getString("messages.obtain-broadcast", "&e{player} has obtained the {halo}!");
        String message = template.replace("{player}", player.getName()).replace("{halo}", halo.display);
        Bukkit.broadcastMessage(ChatColor.translateAlternateColorCodes('&', message));
    }

    @EventHandler public void onHaloPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack stack = event.getItem().getItemStack();
        Halo halo = getHalo(stack);
        if (halo == null || stack.getItemMeta() == null) return;
        if (stack.getItemMeta().getPersistentDataContainer().has(announcedKey, PersistentDataType.BYTE)) return;
        announceObtained(player, halo);
        var meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(announcedKey, PersistentDataType.BYTE, (byte) 1);
        stack.setItemMeta(meta);
        event.getItem().setItemStack(stack);
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { removeVisual(event.getPlayer().getUniqueId()); clearManagedEffects(event.getPlayer()); cooldowns.remove(event.getPlayer().getUniqueId()); }

    @EventHandler public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        Halo halo = getHalo(player.getInventory().getHelmet());
        if (halo == null) return;
        switch (halo) {
            case PHANTOM -> {
                if (!ready(player, "phantom", getConfig().getLong("cooldowns.phantom-seconds", 8))) return;
                Vector direction = player.getLocation().getDirection().normalize().multiply(1.55);
                direction.setY(Math.max(0.35, direction.getY() + 0.25));
                player.setVelocity(direction);
                player.sendMessage(ChatColor.LIGHT_PURPLE + "Phantom Dash!");
            }
            case INVISIBILITY -> {
                if (!ready(player, "invisibility", getConfig().getLong("cooldowns.invisibility-seconds", 30))) return;
                int duration = getConfig().getInt("abilities.invisibility-seconds", 4) * 20;
                player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, duration, 0, true, false, true));
                player.sendMessage(ChatColor.DARK_PURPLE + "The Veil surrounds you.");
            }
            case GUARDIAN -> {
                if (!ready(player, "guardian", getConfig().getLong("cooldowns.guardian-seconds", 25))) return;
                int duration = getConfig().getInt("abilities.guardian-resistance-seconds", 4) * 20;
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, duration, 1, true, true, true));
                player.sendMessage(ChatColor.YELLOW + "Guardian Shield activated!");
            }
            default -> { }
        }
    }

    private boolean ready(Player player, String ability, long seconds) {
        long now = System.currentTimeMillis();
        long next = cooldowns.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>()).getOrDefault(ability, 0L);
        if (now < next) {
            player.sendMessage(ChatColor.RED + "That halo ability is on cooldown for " + ((next - now + 999) / 1000) + "s.");
            return false;
        }
        cooldowns.get(player.getUniqueId()).put(ability, now + Math.max(0, seconds) * 1000L);
        return true;
    }

    @EventHandler public void onDamage(EntityDamageByEntityEvent event) {
        Player attacker = null;
        if (event.getDamager() instanceof Player p) attacker = p;
        else if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player p) attacker = p;
        if (attacker == null) return;
        if (getHalo(attacker.getInventory().getHelmet()) != Halo.VAMPIRE || event.getFinalDamage() <= 0) return;
        double amount = getConfig().getDouble("abilities.vampire-heal", 1.0);
        double max = Objects.requireNonNull(attacker.getAttribute(Attribute.MAX_HEALTH)).getValue();
        attacker.setHealth(Math.min(max, attacker.getHealth() + Math.max(0, amount)));
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            sender.sendMessage(ChatColor.GOLD + "Available halos:");
            for (Halo halo : Halo.values()) sender.sendMessage(ChatColor.YELLOW + halo.id + ChatColor.GRAY + " - " + halo.display + ChatColor.DARK_GRAY + " | " + halo.lore);
            sender.sendMessage(ChatColor.GRAY + "Wear a halo in your helmet slot. Right-click to use active abilities.");
            return true;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("halopvp.admin")) { sender.sendMessage(ChatColor.RED + "No permission."); return true; }
            reloadConfig(); sender.sendMessage(ChatColor.GREEN + "HaloPvP config reloaded."); return true;
        }
        if (args[0].equalsIgnoreCase("give")) {
            if (!sender.hasPermission("halopvp.admin")) { sender.sendMessage(ChatColor.RED + "No permission."); return true; }
            if (args.length < 3) { sender.sendMessage(ChatColor.RED + "Usage: /halo give <player> <halo> [amount]"); return true; }
            Player target = Bukkit.getPlayerExact(args[1]);
            Halo halo = Halo.byId(args[2]);
            if (target == null) { sender.sendMessage(ChatColor.RED + "That player must be online."); return true; }
            if (halo == null) { sender.sendMessage(ChatColor.RED + "Unknown halo. Use /halo list."); return true; }
            int amount = 1;
            if (args.length >= 4) try { amount = Math.max(1, Math.min(64, Integer.parseInt(args[3]))); }
            catch (NumberFormatException ex) { sender.sendMessage(ChatColor.RED + "Amount must be a number."); return true; }
            ItemStack item = createHalo(halo); item.setAmount(amount);
            var itemMeta = item.getItemMeta();
            itemMeta.getPersistentDataContainer().set(announcedKey, PersistentDataType.BYTE, (byte) 1);
            item.setItemMeta(itemMeta);
            Map<Integer, ItemStack> leftovers = target.getInventory().addItem(item);
            leftovers.values().forEach(stack -> target.getWorld().dropItemNaturally(target.getLocation(), stack));
            sender.sendMessage(ChatColor.GREEN + "Gave " + amount + " " + halo.display + " to " + target.getName() + ".");
            target.sendMessage(ChatColor.GOLD + "You received a " + halo.display + "!");
            announceObtained(target, halo);
            return true;
        }
        sender.sendMessage(ChatColor.RED + "Usage: /halo <list|give|reload>");
        return true;
    }

    private List<String> tabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return starts(List.of("list", "give", "reload"), args[0]);
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) return starts(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) return starts(Arrays.stream(Halo.values()).map(h -> h.id).toList(), args[2]);
        return List.of();
    }
    private List<String> starts(List<String> values, String prefix) {
        return values.stream().filter(v -> v.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))).toList();
    }
}
