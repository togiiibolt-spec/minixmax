package mm;

import static mm.MultiMode.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Custom enchantments, stored on the item itself. They work in the survival world only. */
public class Enchants implements Listener {
    enum Type {
        METEOR("Meteor", "sword, axe or bow", "Chance to drop a meteor on the target"),
        ANGEL("Angel", "chestplate", "Heals you when health is low (60s cooldown)"),
        GRAPPLE("Grapple", "bow or crossbow", "Your arrow pulls you to the block it hits"),
        LOKI("Loki", "armour", "Chance to turn invisible when hit"),
        LIFESTEAL("Lifesteal", "sword or axe", "Heals part of the damage you deal"),
        FROST("Frost", "sword, axe or bow", "Slows the target"),
        THUNDER("Thunder", "sword, axe or bow", "Chance of a lightning strike"),
        VENOM("Venom", "sword, axe or bow", "Poisons the target"),
        WITHER("Wither", "sword, axe or bow", "Withers the target"),
        DRILL("Drill", "pickaxe", "Mines a 3x3 area (sneak to mine one block)"),
        TIMBER("Timber", "axe", "Fells the whole tree (sneak to chop one log)"),
        SMELT("Smelt", "pickaxe", "Smelts ores, stone and sand drops"),
        WISDOM("Wisdom", "sword or axe", "More XP from kills"),
        SWIFT("Swift", "boots", "Speed while worn"),
        LEAP("Leap", "boots", "Jump higher while worn"),
        GILLS("Gills", "helmet", "Breathe under water");

        final String label, fits, about;
        Type(String label, String fits, String about) { this.label = label; this.fits = fits; this.about = about; }
    }

    private static final String[] ROMAN = {"", "I", "II", "III"};
    private final MultiMode mm;
    private final NamespacedKey bookKey;
    private final Map<UUID, Long> angelAt = new HashMap<>();
    private boolean ownDamage; // stops our damage from triggering enchants again

    Enchants(MultiMode mm) {
        this.mm = mm;
        bookKey = MultiMode.key("book");
        // add each enchant's book to the shop once
        List<String> listed = mm.data.getStringList("sv.books");
        if (listed.isEmpty() && mm.data.getBoolean("sv.bookshop"))
            for (Type t : Arrays.copyOf(Type.values(), 8)) listed.add(t.name());
        for (Type t : Type.values()) {
            if (listed.contains(t.name()) || mm.sv.shop.entries.size() >= 54) continue;
            mm.sv.shop.entries.add(new Shop.Entry(book(t, 1), "coins", 1500));
            listed.add(t.name());
        }
        mm.data.set("sv.books", listed);
        mm.sv.shop.store();
        Bukkit.getScheduler().runTaskTimer(mm, this::worn, 40, 20);
    }

    private NamespacedKey key(Type t) { return MultiMode.key("ce_" + t.name().toLowerCase()); }

    private int level(PersistentDataContainer c, Type t) {
        Integer n = c.get(key(t), PersistentDataType.INTEGER);
        return n == null ? 0 : n;
    }

    int level(ItemStack i, Type t) {
        return i == null || !i.hasItemMeta() ? 0 : level(i.getItemMeta().getPersistentDataContainer(), t);
    }

    boolean fits(Type t, Material m) {
        String n = m.name();
        boolean sword = n.endsWith("_SWORD"), axe = n.endsWith("_AXE"), bow = m == Material.BOW, pick = n.endsWith("_PICKAXE");
        return switch (t) {
            case ANGEL -> n.endsWith("_CHESTPLATE");
            case LOKI -> n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS");
            case GRAPPLE -> bow || m == Material.CROSSBOW;
            case LIFESTEAL, WISDOM -> sword || axe;
            case DRILL, SMELT -> pick;
            case TIMBER -> axe;
            case SWIFT, LEAP -> n.endsWith("_BOOTS");
            case GILLS -> n.endsWith("_HELMET");
            default -> sword || axe || bow;
        };
    }

    ItemStack book(Type t, int level) {
        ItemStack i = item(Material.ENCHANTED_BOOK, "&d&l" + t.label + " " + ROMAN[level], "&7" + t.about, "&7Fits: " + t.fits,
                "", "&eDrag onto an item to apply");
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(bookKey, PersistentDataType.STRING, t.name() + ":" + level);
        i.setItemMeta(m);
        return i;
    }

    void apply(ItemStack item, Type t, int level) {
        ItemMeta m = item.getItemMeta();
        List<String> lore = m.hasLore() ? new ArrayList<>(m.getLore()) : new ArrayList<>();
        lore.removeIf(line -> ChatColor.stripColor(line).matches(t.label + " I{1,3}"));
        lore.add(color("&d" + t.label + " " + ROMAN[level]));
        m.setLore(lore);
        m.getPersistentDataContainer().set(key(t), PersistentDataType.INTEGER, level);
        item.setItemMeta(m);
    }

    // ---------- commands and applying ----------
    void command(Player p, String[] a) {
        boolean admin = p.hasPermission("mixalmix.admin");
        try {
            if (admin && a.length >= 2 && a[0].equalsIgnoreCase("add")) {
                Type t = Type.valueOf(a[1].toUpperCase());
                int lv = a.length > 2 ? Math.max(1, Math.min(3, Integer.parseInt(a[2]))) : 1;
                ItemStack held = p.getInventory().getItemInMainHand();
                if (!mm.sv.in(p) || held.getAmount() != 1 || !fits(t, held.getType())) { msg(p, "&cIn survival, hold one " + t.fits + "."); return; }
                apply(held, t, lv);
                msg(p, "&aAdded " + t.label + " " + ROMAN[lv]);
                return;
            }
            if (admin && a.length >= 3 && a[0].equalsIgnoreCase("book")) {
                Player to = Bukkit.getPlayerExact(a[1]);
                Type t = Type.valueOf(a[2].toUpperCase());
                int lv = a.length > 3 ? Math.max(1, Math.min(3, Integer.parseInt(a[3]))) : 1;
                if (to == null || !mm.sv.in(to)) { msg(p, "&cThat player must be in survival."); return; }
                give(to, book(t, lv));
                return;
            }
        } catch (IllegalArgumentException ex) { msg(p, "&cUnknown enchant or level. Use /ce to see the list."); return; }
        Menu menu = new Menu("Custom Enchants", 5).theme(Material.MAGENTA_STAINED_GLASS_PANE);
        Type[] all = Type.values();
        for (int n = 0; n < all.length; n++) {
            Type t = all[n];
            int slot = 10 + n / 7 * 9 + n % 7;
            menu.set(slot, book(t, 1), e -> {
                if (!admin || !mm.sv.in(p)) return;
                give(p, book(t, e.isRightClick() ? 3 : 1));
            });
        }
        menu.open(p);
        msg(p, admin ? "Left click: level I book. Right click: level III." : "Buy books in /shop, then drag one onto your item.");
    }

    @EventHandler(ignoreCancelled = true) public void drag(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !mm.sv.in(p) || p.getGameMode() == GameMode.CREATIVE) return;
        ItemStack book = e.getCursor(), target = e.getCurrentItem();
        if (e.getClick() != ClickType.LEFT || !p.getInventory().equals(e.getClickedInventory())) return;
        if (book == null || !book.hasItemMeta() || target == null || target.getType().isAir()) return;
        String data = book.getItemMeta().getPersistentDataContainer().get(bookKey, PersistentDataType.STRING);
        if (data == null) return;
        String[] a = data.split(":");
        Type t = Type.valueOf(a[0]);
        int lv = Integer.parseInt(a[1]);
        if (target.getAmount() != 1 || !fits(t, target.getType()) || level(target, t) >= lv) return;
        e.setCancelled(true);
        ItemStack result = target.clone();
        apply(result, t, lv);
        e.setCurrentItem(result);
        ItemStack rest = book.clone();
        rest.setAmount(rest.getAmount() - 1);
        p.setItemOnCursor(rest.getAmount() == 0 ? null : rest);
        p.playSound(p.getLocation(), "block.enchantment_table.use", 1, 1);
    }

    // ---------- powers ----------
    private void potion(LivingEntity e, String name, int seconds, int amplifier) {
        PotionEffectType type = PotionEffectType.getByKey(NamespacedKey.minecraft(name));
        if (type != null) e.addPotionEffect(new PotionEffect(type, seconds * 20, amplifier));
    }

    private boolean chance(double c) { return Math.random() < c; }

    private void hurt(LivingEntity target, double amount, Player by) {
        ownDamage = true;
        try { target.damage(amount, by); } finally { ownDamage = false; }
    }

    private void onHit(Player p, LivingEntity target, PersistentDataContainer weapon) {
        int n;
        if ((n = level(weapon, Type.FROST)) > 0) potion(target, "slowness", 1 + n, n - 1);
        if ((n = level(weapon, Type.VENOM)) > 0) potion(target, "poison", 2 + n, 0);
        if ((n = level(weapon, Type.WITHER)) > 0) potion(target, "wither", 2 + n, 0);
        if ((n = level(weapon, Type.THUNDER)) > 0 && chance(0.1 * n)) {
            target.getWorld().strikeLightningEffect(target.getLocation());
            Bukkit.getScheduler().runTask(mm, () -> { if (target.isValid()) hurt(target, 4, p); });
        }
        if ((n = level(weapon, Type.METEOR)) > 0 && chance(0.08 * n)) meteor(p, target, n);
    }

    private void meteor(Player p, LivingEntity target, int n) {
        Location at = target.getLocation();
        for (int i = 0; i < 10; i++) {
            int step = i;
            Bukkit.getScheduler().runTaskLater(mm, () -> {
                Location l = at.clone().add(0, 10 - step, 0);
                l.getWorld().spawnParticle(Particle.FLAME, l, 30, 0.3, 0.3, 0.3, 0.02);
                if (step < 9) return;
                l.getWorld().spawnParticle(Particle.LAVA, at, 30, 1, 0.3, 1);
                l.getWorld().playSound(at, "entity.generic.explode", 1, 1);
                // particles only, so no blocks are ever broken
                if (target.isValid() && target.getWorld().equals(at.getWorld())) hurt(target, 3 * n, p);
                for (Entity x : at.getWorld().getNearbyEntities(at, 3, 2, 3))
                    if (x instanceof Monster m && x != target && mm.botType(x) == null) hurt(m, 2 * n, p);
            }, i * 2L);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH) public void hit(EntityDamageByEntityEvent e) {
        if (ownDamage || !(e.getEntity() instanceof LivingEntity target) || mm.botType(target) != null) return;
        if (e.getDamager() instanceof Player p && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK && mm.sv.in(p) && !mm.sv.inLobby(p)) {
            ItemStack held = p.getInventory().getItemInMainHand();
            if (!held.hasItemMeta() || held.getType() == Material.BOW) return;
            onHit(p, target, held.getItemMeta().getPersistentDataContainer());
            int steal = level(held, Type.LIFESTEAL);
            if (steal > 0) p.setHealth(Math.min(20, p.getHealth() + e.getFinalDamage() * 0.1 * steal));
        } else if (e.getDamager() instanceof Projectile a && a.getShooter() instanceof Player p && mm.sv.in(p) && !mm.sv.inLobby(p)) {
            onHit(p, target, a.getPersistentDataContainer());
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH) public void defend(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !mm.sv.in(p) || mm.sv.inLobby(p)) return;
        int loki = 0;
        for (ItemStack i : p.getInventory().getArmorContents()) loki = Math.max(loki, level(i, Type.LOKI));
        if (loki > 0 && e instanceof EntityDamageByEntityEvent && chance(0.08 * loki)) {
            potion(p, "invisibility", 2 * loki, 0);
            p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 60, 0.4, 0.8, 0.4, 0.2);
        }
        int angel = level(p.getInventory().getChestplate(), Type.ANGEL);
        double after = p.getHealth() - e.getFinalDamage();
        if (angel > 0 && after > 0 && after <= 6 && System.currentTimeMillis() - angelAt.getOrDefault(p.getUniqueId(), 0L) > 60_000) {
            angelAt.put(p.getUniqueId(), System.currentTimeMillis());
            potion(p, "regeneration", 3 + 2 * angel, 1);
            p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 80, 0.5, 1, 0.5, 0.1);
            p.playSound(p.getLocation(), "block.beacon.activate", 1, 1.5f);
        }
    }

    @EventHandler(ignoreCancelled = true) public void shoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !mm.sv.in(p) || mm.sv.inLobby(p)) return;
        ItemStack bow = e.getBow();
        for (Type t : Type.values()) {
            int n = level(bow, t);
            if (n > 0) e.getProjectile().getPersistentDataContainer().set(key(t), PersistentDataType.INTEGER, n);
        }
    }

    @EventHandler public void land(ProjectileHitEvent e) {
        if (e.getHitBlock() == null || !(e.getEntity().getShooter() instanceof Player p)) return;
        int n = level(e.getEntity().getPersistentDataContainer(), Type.GRAPPLE);
        if (n == 0 || !p.getWorld().equals(e.getEntity().getWorld()) || !mm.sv.in(p)) return;
        var pull = e.getEntity().getLocation().toVector().subtract(p.getLocation().toVector());
        double dist = pull.length();
        if (dist < 2 || dist > 20 + 10 * n) return;
        p.setVelocity(pull.normalize().multiply(Math.min(2.5, 0.6 + dist / 15)).setY(Math.min(1.2, 0.4 + pull.getY())));
        p.setFallDistance(0);
        e.getEntity().remove();
    }

    // ---------- tool and armour enchants ----------
    private final Set<UUID> mining = new HashSet<>();

    private boolean active(Player p) { return mm.sv.in(p) && !mm.sv.inLobby(p); }

    private void worn() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!active(p)) continue;
            var inv = p.getInventory();
            int swift = level(inv.getBoots(), Type.SWIFT), leap = level(inv.getBoots(), Type.LEAP);
            if (swift > 0) potion(p, "speed", 3, swift - 1);
            if (leap > 0) potion(p, "jump_boost", 3, leap - 1);
            if (level(inv.getHelmet(), Type.GILLS) > 0) potion(p, "water_breathing", 3, 0);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR) public void mine(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (!active(p) || p.isSneaking() || mining.contains(p.getUniqueId())) return;
        ItemStack tool = p.getInventory().getItemInMainHand();
        List<Block> more = new ArrayList<>();
        Block start = e.getBlock();
        if (level(tool, Type.TIMBER) > 0 && Tag.LOGS.isTagged(start.getType())) {
            Deque<Block> queue = new ArrayDeque<>(List.of(start));
            Set<Block> seen = new HashSet<>(queue);
            while (!queue.isEmpty() && more.size() < 64) {
                Block b = queue.poll();
                for (int x = -1; x <= 1; x++)
                    for (int y = 0; y <= 1; y++)
                        for (int z = -1; z <= 1; z++) {
                            Block next = b.getRelative(x, y, z);
                            if (Tag.LOGS.isTagged(next.getType()) && seen.add(next)) { queue.add(next); more.add(next); }
                        }
            }
        } else if (level(tool, Type.DRILL) > 0 && start.isPreferredTool(tool)) {
            // the plane to dig is the one the player is facing
            var look = p.getLocation().getDirection();
            BlockFace face = Math.abs(look.getY()) > 0.7 ? BlockFace.UP
                    : Math.abs(look.getX()) > Math.abs(look.getZ()) ? BlockFace.EAST : BlockFace.SOUTH;
            for (int a = -1; a <= 1; a++)
                for (int b = -1; b <= 1; b++) {
                    Block next = face.getModY() != 0 ? start.getRelative(a, 0, b)
                            : face.getModX() != 0 ? start.getRelative(0, a, b) : start.getRelative(a, b, 0);
                    float hard = next.getType().getHardness();
                    if (next.equals(start) || next.getType().isAir() || next.isLiquid() || hard < 0 || hard > 30
                            || next.getState() instanceof Container || !next.isPreferredTool(tool)) continue;
                    more.add(next);
                }
        }
        if (more.isEmpty()) return;
        Material using = tool.getType();
        // breakBlock fires the normal event, so land protection plugins still apply
        Bukkit.getScheduler().runTask(mm, () -> {
            mining.add(p.getUniqueId());
            try {
                for (Block b : more) {
                    if (!p.isOnline() || !active(p) || p.getInventory().getItemInMainHand().getType() != using) break;
                    if (!b.getWorld().equals(p.getWorld())) break;
                    p.breakBlock(b);
                }
            } finally { mining.remove(p.getUniqueId()); }
        });
    }

    @EventHandler(ignoreCancelled = true) public void smelt(BlockDropItemEvent e) {
        if (!active(e.getPlayer()) || level(e.getPlayer().getInventory().getItemInMainHand(), Type.SMELT) == 0) return;
        for (Item drop : e.getItems()) {
            ItemStack s = drop.getItemStack();
            Material out = switch (s.getType().name()) {
                case "RAW_IRON" -> Material.IRON_INGOT;
                case "RAW_GOLD" -> Material.GOLD_INGOT;
                case "RAW_COPPER" -> Material.COPPER_INGOT;
                case "COBBLESTONE" -> Material.STONE;
                case "SAND" -> Material.GLASS;
                default -> null;
            };
            if (out != null) drop.setItemStack(new ItemStack(out, s.getAmount()));
        }
    }

    @EventHandler public void kill(EntityDeathEvent e) {
        Player p = e.getEntity().getKiller();
        if (p == null || e.getEntity() instanceof Player || !active(p)) return;
        int n = level(p.getInventory().getItemInMainHand(), Type.WISDOM);
        if (n > 0) e.setDroppedExp((int) (e.getDroppedExp() * (1 + 0.5 * n)));
    }
}
