package mm;

import static mm.MultiMode.*;
import java.io.File;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerChangedWorldEvent;

/** Extra protected worlds (hubs, event maps) that the owner builds and players visit. */
public class Maps implements Listener {
    private final MultiMode mm;

    Maps(MultiMode mm) {
        this.mm = mm;
        for (String n : names()) load(n, mm.data.getString("maps." + n + ".type", "void"));
    }

    List<String> names() {
        var s = mm.data.getConfigurationSection("maps");
        return s == null ? new ArrayList<>() : new ArrayList<>(s.getKeys(false));
    }

    private World load(String name, String type) {
        if (type.equals("void")) return MultiMode.voidWorld(name);
        WorldCreator c = new WorldCreator(name);
        if (type.equals("flat")) c.type(WorldType.FLAT);
        return c.createWorld();
    }

    private boolean isMap(World w) { return names().contains(w.getName()) && !mm.isLobby(w); }

    private void register(String name, String type, World w) {
        mm.data.set("maps." + name + ".type", type);
        Location s = w.getSpawnLocation().add(0.5, 0, 0.5);
        mm.data.set("maps." + name + ".spawn", loc(s));
        mm.save();
    }

    void command(Player p, String[] a) {
        boolean admin = p.hasPermission("mixalmix.admin");
        String sub = a.length > 0 ? a[0].toLowerCase() : "";
        String name = a.length > 1 ? a[1].toLowerCase() : "";
        if (sub.equals("tp")) { go(p, name); return; }
        if (!admin || sub.isEmpty()) { menu(p); return; }
        switch (sub) {
            case "create" -> {
                String type = a.length > 2 ? a[2].toLowerCase() : "void";
                if (!List.of("void", "flat", "normal").contains(type)) { msg(p, "&c/map create <name> [void|flat|normal]"); return; }
                if (mm.badWorldName(p, name)) return;
                World w = load(name, type);
                if (type.equals("void")) {
                    for (int x = -8; x <= 8; x++)
                        for (int z = -8; z <= 8; z++) w.getBlockAt(x, 100, z).setType(Material.SMOOTH_QUARTZ, false);
                    w.setSpawnLocation(0, 101, 0);
                }
                register(name, type, w);
                go(p, name);
                p.setGameMode(GameMode.CREATIVE);
                msg(p, "&aMap created. Build it, then /map setspawn.");
            }
            case "import" -> {
                // the folder must already be in the server folder
                if (!name.matches("[a-z0-9_-]{1,32}") || !new File(Bukkit.getWorldContainer(), name + "/level.dat").exists() || Bukkit.getWorld(name) != null) {
                    msg(p, "&cPut an unused world folder (lowercase name, with level.dat) in the server folder.");
                    return;
                }
                String type = a.length > 2 && a[2].equalsIgnoreCase("void") ? "void" : "normal";
                register(name, type, load(name, type));
                msg(p, "&aImported. /map tp " + name);
            }
            case "setspawn" -> {
                String n = p.getWorld().getName();
                if (!names().contains(n)) { msg(p, "&cStand in one of your maps."); return; }
                mm.data.set("maps." + n + ".spawn", loc(p.getLocation()));
                mm.save();
                msg(p, "&aMap spawn saved.");
            }
            case "lobby" -> {
                Location l = loc(mm.data.getString("maps." + name + ".spawn"));
                if (l == null) { msg(p, "&cUnknown map."); return; }
                mm.data.set("lobby", loc(l));
                mm.save();
                msg(p, "&a" + name + " is now the main lobby. Set duel areas and FFA again there.");
            }
            case "remove" -> {
                if (!names().contains(name)) { msg(p, "&cUnknown map."); return; }
                mm.data.set("maps." + name, null);
                mm.save();
                msg(p, "Map removed from the list. Its folder was not deleted.");
            }
            default -> msg(p, "/map create <name> [void|flat|normal] | import <folder> [void] | tp <name> | setspawn | lobby <name> | remove <name>");
        }
    }

    void go(Player p, String name) {
        Location l = names().contains(name) ? loc(mm.data.getString("maps." + name + ".spawn")) : null;
        if (l == null) { msg(p, "&cUnknown map."); return; }
        mm.pvp.forfeit(p);
        mm.bw.leave(p, false);
        p.teleport(l);
    }

    void menu(Player p) {
        Menu m = new Menu("Maps", 6);
        List<String> list = names();
        for (int i = 0; i < Math.min(54, list.size()); i++) {
            String n = list.get(i);
            m.set(i, item(Material.FILLED_MAP, "&a&l" + n, "&eClick to travel"), e -> { p.closeInventory(); go(p, n); });
        }
        if (list.isEmpty()) m.set(22, item(Material.BARRIER, "&7No maps yet", "&7OP: /map create <name>"), null);
        m.open(p);
    }

    private boolean locked(Player p) {
        return isMap(p.getWorld()) && !(p.getGameMode() == GameMode.CREATIVE && p.hasPermission("mixalmix.admin"));
    }

    @EventHandler public void arrive(PlayerChangedWorldEvent e) {
        if (!mm.isEnabled()) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(mm, () -> {
            if (isMap(p.getWorld()) && p.getGameMode() != GameMode.CREATIVE) p.setGameMode(GameMode.ADVENTURE);
        });
    }
    @EventHandler public void place(BlockPlaceEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void breaking(BlockBreakEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void hurt(EntityDamageEvent e) { if (e.getEntity() instanceof Player p && isMap(p.getWorld())) e.setCancelled(true); }
    @EventHandler public void hunger(FoodLevelChangeEvent e) { if (isMap(e.getEntity().getWorld())) e.setCancelled(true); }
}
