package mm;

import static mm.MultiMode.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Custom enchanting table offering vanilla and Mixalmix enchants for XP levels. */
public class Table implements Listener {
    private final MultiMode mm;

    Table(MultiMode mm) {
        this.mm = mm;
        String name = mm.data.getString("sv.lobbyworld");
        World lobby = name == null ? null : Bukkit.getWorld(name);
        if (lobby != null && !mm.data.getBoolean("sv.tableplaced")) {
            Block b = lobby.getBlockAt(5, 101, 0);
            if (b.getType().isAir()) {
                b.setType(Material.ENCHANTING_TABLE);
                add(b);
            }
            mm.data.set("sv.tableplaced", true);
            mm.save();
        }
    }

    private static String id(Block b) { return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ(); }

    private void add(Block b) {
        List<String> l = mm.data.getStringList("tables");
        if (!l.contains(id(b))) l.add(id(b));
        mm.data.set("tables", l);
        mm.save();
    }

    /** /etable [set|remove] */
    void command(Player p, String[] a) {
        if (!p.hasPermission("mixalmix.admin")) { msg(p, "&cUse the enchant table in the survival lobby."); return; }
        if (a.length == 0) { open(p); return; }
        Block b = p.getTargetBlockExact(5);
        if (b == null || b.getType() != Material.ENCHANTING_TABLE) { msg(p, "&cLook at an enchanting table."); return; }
        if (a[0].equalsIgnoreCase("set")) add(b);
        else {
            List<String> l = mm.data.getStringList("tables");
            l.remove(id(b));
            mm.data.set("tables", l);
            mm.save();
        }
        msg(p, "&aSaved.");
    }

    @EventHandler public void use(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null
                || e.getClickedBlock().getType() != Material.ENCHANTING_TABLE
                || !mm.data.getStringList("tables").contains(id(e.getClickedBlock()))) return;
        e.setCancelled(true);
        open(e.getPlayer());
    }

    @SuppressWarnings("deprecation")
    private void open(Player p) {
        if (!mm.sv.in(p)) { msg(p, "&cThe enchant table works in survival."); return; }
        ItemStack held = p.getInventory().getItemInMainHand();
        if (held.getType().isAir() || held.getAmount() != 1) { msg(p, "&cHold one item you want to enchant."); return; }
        Menu m = new Menu("Enchant Table", 6).theme(Material.PURPLE_STAINED_GLASS_PANE);
        m.set(4, held.clone(), null);
        int slot = 9;
        for (Enchants.Type t : Enchants.Type.values()) {
            if (!mm.enchants.fits(t, held.getType()) || slot >= 45) continue;
            int now = mm.enchants.level(held, t), next = now + 1, cost = 10 * next;
            m.set(slot++, item(Material.ENCHANTED_BOOK, "&d&l" + t.label, "&7" + t.about, "&7Level: &f" + now + "/3",
                    now >= 3 ? "&aMaxed" : "&eCost: " + cost + " XP levels"), e -> {
                ItemStack item = p.getInventory().getItemInMainHand();
                if (now >= 3 || item.getAmount() != 1 || !mm.enchants.fits(t, item.getType()) || mm.enchants.level(item, t) != now || !pay(p, cost)) return;
                mm.enchants.apply(item, t, next);
                done(p);
            });
        }
        for (Enchantment en : Enchantment.values()) {
            if (slot >= 54 || !en.canEnchantItem(held)) continue;
            int now = held.getEnchantmentLevel(en), next = now + 1, cost = 5 * next;
            boolean clash = now == 0 && held.getEnchantments().keySet().stream().anyMatch(o -> en.conflictsWith(o));
            boolean maxed = now >= en.getMaxLevel();
            String label = en.getKey().getKey().replace('_', ' ');
            m.set(slot++, item(Material.BOOK, "&b&l" + label.toUpperCase(), "&7Level: &f" + now + "/" + en.getMaxLevel(),
                    maxed ? "&aMaxed" : clash ? "&cClashes with another enchant" : "&eCost: " + cost + " XP levels"), e -> {
                ItemStack item = p.getInventory().getItemInMainHand();
                if (maxed || clash || item.getAmount() != 1 || !en.canEnchantItem(item) || item.getEnchantmentLevel(en) != now || !pay(p, cost)) return;
                item.addUnsafeEnchantment(en, next);
                done(p);
            });
        }
        m.open(p);
    }

    private boolean pay(Player p, int levels) {
        if (p.getGameMode() == GameMode.CREATIVE) return true;
        if (p.getLevel() < levels) { msg(p, "&cYou need " + levels + " XP levels."); return false; }
        p.setLevel(p.getLevel() - levels);
        return true;
    }

    private void done(Player p) {
        p.playSound(p.getLocation(), "block.enchantment_table.use", 1, 1);
        open(p);
    }
}
