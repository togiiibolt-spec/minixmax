package mm;

import static mm.MultiMode.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Original armour sets, tools, weapons and gadgets. Powers work in survival only. */
public class Gear implements Listener {
    private static final String[] PIECES = {"helmet", "chestplate", "leggings", "boots", "sword", "axe", "pickaxe", "bow"};

    enum Set_ {
        STARFORGED("&3", 0x14285A, Material.NETHER_STAR, "speed", "jump_boost"),
        EMBERGUARD("&c", 0x8B1A0E, Material.BLAZE_POWDER, "fire_resistance", "strength"),
        TIDECALLER("&9", 0x1B5E9E, Material.HEART_OF_THE_SEA, "water_breathing", "dolphins_grace"),
        SHADOWSTALKER("&8", 0x151515, Material.ENDER_EYE, "night_vision", "speed"),
        EARTHWARDEN("&2", 0x3C5A22, Material.EMERALD, "resistance", "haste"),
        STORMRIDER("&e", 0xB8A21C, Material.FEATHER, "slow_falling", "jump_boost");

        final String code; final int rgb; final Material icon; final String[] effects;
        Set_(String code, int rgb, Material icon, String... effects) { this.code = code; this.rgb = rgb; this.icon = icon; this.effects = effects; }
        String label() { return name().charAt(0) + name().substring(1).toLowerCase(); }
    }

    private final MultiMode mm;
    private final NamespacedKey tag;
    private final Map<String, Long> cooldown = new HashMap<>();
    private final Set<Projectile> arrows = new HashSet<>();

    Gear(MultiMode mm) {
        this.mm = mm;
        tag = MultiMode.key("gear");
        Bukkit.getScheduler().runTaskTimer(mm, this::tick, 20, 5);
    }

    private ItemStack piece(Set_ set, String part) {
        Material type = switch (part) {
            case "helmet" -> Material.LEATHER_HELMET;
            case "chestplate" -> Material.LEATHER_CHESTPLATE;
            case "leggings" -> Material.LEATHER_LEGGINGS;
            case "boots" -> Material.LEATHER_BOOTS;
            case "sword" -> Material.NETHERITE_SWORD;
            case "axe" -> Material.NETHERITE_AXE;
            case "pickaxe" -> Material.NETHERITE_PICKAXE;
            default -> Material.BOW;
        };
        String about = "&7Full set: " + String.join(", ", set.effects).replace('_', ' ');
        ItemStack i = item(type, set.code + "&l" + set.label() + " &f&l" + Character.toUpperCase(part.charAt(0)) + part.substring(1),
                "&8Legendary", part.equals("sword") ? "&bSneak + right click: burst" : about);
        ItemMeta m = i.getItemMeta();
        if (m instanceof LeatherArmorMeta l) l.setColor(Color.fromRGB(set.rgb));
        String[] enchants = switch (part) {
            case "sword" -> new String[]{"sharpness:6", "looting:3"};
            case "axe" -> new String[]{"sharpness:5", "efficiency:5"};
            case "pickaxe" -> new String[]{"efficiency:6", "fortune:3"};
            case "bow" -> new String[]{"power:6", "infinity:1"};
            default -> new String[]{"protection:5"};
        };
        for (String e : enchants) {
            String[] a = e.split(":");
            m.addEnchant(Enchantment.getByKey(NamespacedKey.minecraft(a[0])), Integer.parseInt(a[1]), true);
        }
        m.setUnbreakable(true);
        m.getPersistentDataContainer().set(tag, PersistentDataType.STRING, set.name() + ":" + part);
        i.setItemMeta(m);
        return i;
    }

    private ItemStack gadget(String id) {
        ItemStack i = switch (id) {
            case "dash" -> item(Material.FEATHER, "&b&lDash Feather", "&7Right click to dash (5s)");
            case "heal" -> item(Material.GHAST_TEAR, "&d&lHealing Charm", "&7Right click to heal (60s)");
            default -> item(Material.BLAZE_ROD, "&6&lEmber Wand", "&7Right click to cast a fireball (8s)");
        };
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(tag, PersistentDataType.STRING, "gadget:" + id);
        i.setItemMeta(m);
        return i;
    }

    private String id(ItemStack i) {
        return i == null || !i.hasItemMeta() ? null : i.getItemMeta().getPersistentDataContainer().get(tag, PersistentDataType.STRING);
    }

    /** Items made by older versions were tagged with the piece name only. */
    private String part(ItemStack i) {
        String s = id(i);
        return s == null ? "" : s.substring(s.indexOf(':') + 1);
    }

    private Set_ setOf(ItemStack i) {
        String s = id(i);
        if (s == null || s.startsWith("gadget:")) return null;
        return s.contains(":") ? Set_.valueOf(s.substring(0, s.indexOf(':'))) : Set_.STARFORGED;
    }

    private Set_ fullSet(Player p) {
        Set_ found = null;
        for (ItemStack i : p.getInventory().getArmorContents()) {
            Set_ s = setOf(i);
            if (s == null || (found != null && s != found)) return null;
            found = s;
        }
        return found;
    }

    /** /gear [give <player> [set] [piece|all]] */
    void command(Player p, String[] a) {
        if (!p.hasPermission("mixalmix.admin")) { msg(p, "&cNo permission."); return; }
        if (a.length == 0) { armoury(p); return; }
        Player to = a.length >= 2 && a[0].equalsIgnoreCase("give") ? Bukkit.getPlayerExact(a[1]) : null;
        if (to == null || !mm.sv.in(to)) { msg(p, "&c/gear give <player in survival> [set] [piece|all]"); return; }
        Set_ set = Set_.STARFORGED;
        String what = "all";
        for (int i = 2; i < a.length; i++) {
            String w = a[i].toLowerCase();
            if (w.equals("all") || Arrays.asList(PIECES).contains(w)) what = w;
            else try { set = Set_.valueOf(w.toUpperCase()); }
            catch (IllegalArgumentException ex) { msg(p, "&cUnknown set or piece: " + w); return; }
        }
        for (String s : PIECES) if (what.equals("all") || what.equals(s)) give(to, piece(set, s));
        msg(p, "&aGiven.");
    }

    private void armoury(Player p) {
        Menu m = new Menu("Armoury", 4).theme(Material.CYAN_STAINED_GLASS_PANE);
        int slot = 10;
        for (Set_ s : Set_.values()) m.set(slot++, item(s.icon, s.code + "&l" + s.label(), "&eClick to view"), e -> pieces(p, s));
        String[] gadgets = {"dash", "heal", "wand"};
        for (int n = 0; n < 3; n++) {
            String g = gadgets[n];
            m.set(21 + n, gadget(g), e -> { if (mm.sv.in(p)) give(p, gadget(g)); else msg(p, "&cGo to survival first."); });
        }
        m.open(p);
    }

    private void pieces(Player p, Set_ set) {
        Menu m = new Menu(set.label() + " set", 4).theme(Material.CYAN_STAINED_GLASS_PANE);
        for (int n = 0; n < PIECES.length; n++) {
            String s = PIECES[n];
            m.set(n < 4 ? 10 + n * 2 : 19 + (n - 4) * 2, piece(set, s), e -> { if (mm.sv.in(p)) give(p, piece(set, s)); else msg(p, "&cGo to survival first."); });
        }
        m.set(31, item(Material.ARROW, "&7Back"), e -> armoury(p));
        m.open(p);
    }

    private void effect(Player p, String key) {
        PotionEffectType t = PotionEffectType.getByKey(NamespacedKey.minecraft(key));
        if (t != null) p.addPotionEffect(new PotionEffect(t, key.equals("night_vision") ? 260 : 40, 0, true, false));
    }

    private boolean ready(Player p, String what, int seconds) {
        String k = p.getUniqueId() + what;
        if (System.currentTimeMillis() - cooldown.getOrDefault(k, 0L) < seconds * 1000L) return false;
        cooldown.put(k, System.currentTimeMillis());
        return true;
    }

    private void tick() {
        arrows.removeIf(a -> !a.isValid() || a.isOnGround() || a.getTicksLived() > 100);
        arrows.forEach(a -> a.getWorld().spawnParticle(Particle.END_ROD, a.getLocation(), 4, 0.05, 0.05, 0.05, 0.01));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!mm.sv.in(p) || p.getGameMode() == GameMode.SPECTATOR) continue;
            Set_ set = fullSet(p);
            if (set == null) continue;
            for (String e : set.effects) effect(p, e);
            if (set != Set_.STARFORGED) continue;
            double yaw = Math.toRadians(p.getLocation().getYaw());
            double bx = Math.sin(yaw), bz = -Math.cos(yaw), sx = Math.cos(yaw), sz = Math.sin(yaw);
            for (int side = -1; side <= 1; side += 2)
                for (int k = 1; k <= 7; k++) {
                    double out = 0.18 * k, up = 1.2 + Math.sin(k / 7.0 * Math.PI) * 0.6 - k * 0.03;
                    Location l = p.getLocation().add(bx * 0.4 + sx * out * side, up, bz * 0.4 + sz * out * side);
                    p.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, l, 1, 0, 0, 0, 0);
                }
        }
    }

    @EventHandler public void use(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        String id = id(e.getItem());
        if (id == null || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)
                || !mm.sv.in(p) || mm.sv.inLobby(p)) return;
        if (id.equals("gadget:dash") && ready(p, id, 5)) {
            p.setVelocity(p.getLocation().getDirection().multiply(1.4).setY(0.4));
            p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation(), 30, 0.3, 0.2, 0.3, 0.05);
        } else if (id.equals("gadget:heal") && ready(p, id, 60)) {
            p.setHealth(Math.min(20, p.getHealth() + 10));
            p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 1.5, 0), 12, 0.5, 0.5, 0.5);
        } else if (id.equals("gadget:wand") && ready(p, id, 8)) {
            SmallFireball f = p.launchProjectile(SmallFireball.class);
            f.setIsIncendiary(false);
            f.setYield(0);
        } else if (part(e.getItem()).equals("sword") && p.isSneaking() && ready(p, "burst", 10)) {
            p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 120, 0.2, 0.2, 0.2, 0.35);
            p.playSound(p.getLocation(), "entity.firework_rocket.large_blast", 1, 1);
            for (Entity x : p.getNearbyEntities(5, 3, 5)) {
                if (!(x instanceof Monster mob) || mm.botType(x) != null) continue;
                mob.damage(8, p);
                var push = x.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
                if (push.lengthSquared() > 0.01) x.setVelocity(push.normalize().multiply(1.1).setY(0.45));
            }
        }
    }

    @EventHandler public void noPlace(BlockPlaceEvent e) { if (id(e.getItemInHand()) != null) e.setCancelled(true); }

    @EventHandler public void fall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && e.getEntity() instanceof Player p && mm.sv.in(p)
                && fullSet(p) == Set_.STARFORGED) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void shoot(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player p && mm.sv.in(p) && part(e.getBow()).equals("bow") && e.getProjectile() instanceof Projectile a) arrows.add(a);
    }
}
