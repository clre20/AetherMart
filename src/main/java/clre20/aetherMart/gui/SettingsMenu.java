package clre20.aetherMart.gui;

import clre20.aetherMart.AetherMart;
import clre20.aetherMart.player.PlayerData;
import clre20.aetherMart.util.TimeUtil;
import clre20.aetherMart.util.Vars;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.Map;

/**
 * 個人設定：每種通知的開關、綁定狀態、受罰狀態。
 * 交易類只有 Discord 私訊；出價被超越、快結束、管理員操作可分別開關遊戲內與 Discord；新拍賣上架只有遊戲內。
 */
public final class SettingsMenu extends Menu {

    private enum Kind { DISCORD, BOTH, GAME }

    private record Entry(int flag, String key, Material icon, int slot, Kind kind) {
    }

    private static final Entry[] ENTRIES = {
            new Entry(PlayerData.N_PURCHASE, "purchase", Material.EMERALD, 10, Kind.DISCORD),
            new Entry(PlayerData.N_WON, "won", Material.GOLD_BLOCK, 11, Kind.DISCORD),
            new Entry(PlayerData.N_SOLD, "sold", Material.GOLD_NUGGET, 12, Kind.DISCORD),
            new Entry(PlayerData.N_LISTED, "listed", Material.WRITABLE_BOOK, 13, Kind.DISCORD),
            new Entry(PlayerData.N_REMOVED, "removed", Material.HOPPER, 14, Kind.DISCORD),
            new Entry(PlayerData.N_EXPIRED, "expired", Material.CLOCK, 15, Kind.DISCORD),
            new Entry(PlayerData.N_OUTBID, "outbid", Material.ARROW, 16, Kind.BOTH),
            new Entry(PlayerData.N_ENDING, "ending", Material.RECOVERY_COMPASS, 21, Kind.BOTH),
            new Entry(PlayerData.N_ADMIN, "admin", Material.COMMAND_BLOCK, 22, Kind.BOTH),
            new Entry(PlayerData.N_NEW_LISTING, "new-listing", Material.BELL, 23, Kind.GAME),
    };

    public SettingsMenu(AetherMart plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    public String getMenuId() {
        return "settings";
    }

    @Override
    protected String titleKey() {
        return "gui.settings.title";
    }

    @Override
    protected int rows() {
        return 4;
    }

    @Override
    protected void build() {
        for (int i = 0; i < 36; i++) {
            set(i, plugin.icons().filler());
        }
        PlayerData d = plugin.players().get(viewer.getUniqueId());
        String link;
        if (!plugin.bot().configured() || !plugin.config().personalEnabled) {
            link = plain("gui.settings.link.disabled", Map.of());
        } else if (!plugin.links().available()) {
            link = plain("gui.settings.link.unavailable", Map.of());
        } else if (plugin.links().isLinked(viewer.getUniqueId())) {
            link = plain("gui.settings.link.linked", Map.of());
        } else {
            link = plain("gui.settings.link.not-linked", Map.of());
        }
        long now = System.currentTimeMillis();
        String penalty = d == null ? plain("common.loading-short", Map.of())
                : d.banned(now) ? plain("gui.settings.penalty.banned", Vars.of("until",
                TimeUtil.format(d.bannedUntil, plugin.config().zone, TimeUtil.DATE_TIME_SHORT)))
                : plain("gui.settings.penalty.none", Map.of());
        String debt = d == null ? "" : plugin.guard().debtText(d);
        set(4, plugin.icons().of(Material.NAME_TAG, "gui.settings.status", Vars.of("player", viewer.getName(), "link", link,
                "penalty", penalty, "debt", debt)));
        for (Entry en : ENTRIES) {
            int flag = en.flag();
            int gameBit = flag << PlayerData.GAME_SHIFT;
            boolean dc = d != null && d.notifyEnabled(flag);
            boolean game = d != null && d.gameEnabled(flag);
            boolean on = switch (en.kind()) {
                case DISCORD -> dc;
                case GAME -> game;
                case BOTH -> dc || game;
            };
            String state = switch (en.kind()) {
                case DISCORD -> plain(dc ? "gui.settings.on" : "gui.settings.off", Map.of());
                case GAME -> plain(game ? "gui.settings.on" : "gui.settings.off", Map.of());
                case BOTH -> plain("gui.settings.state." + (dc && game ? "both" : game ? "game" : dc ? "discord" : "none"), Map.of());
            };
            set(en.slot(), plugin.icons().glow(plugin.icons().of(on ? en.icon() : Material.GRAY_DYE, "gui.settings.notify." + en.key(),
                    Vars.of("state", state)), on), e -> {
                PlayerData pd = plugin.players().get(viewer.getUniqueId());
                if (pd == null) {
                    plugin.messages().send(viewer, "common.loading");
                    return;
                }
                switch (en.kind()) {
                    case DISCORD -> plugin.players().setNotify(viewer.getUniqueId(), flag, !pd.notifyEnabled(flag));
                    case GAME -> plugin.players().setNotify(viewer.getUniqueId(), gameBit, !pd.gameEnabled(flag));
                    case BOTH -> {
                        // 循環：全開 → 只遊戲內 → 只 Discord → 全關 → 全開
                        boolean g = pd.gameEnabled(flag);
                        boolean c = pd.notifyEnabled(flag);
                        boolean ng;
                        boolean nc;
                        if (g && c) {
                            ng = true;
                            nc = false;
                        } else if (g) {
                            ng = false;
                            nc = true;
                        } else if (c) {
                            ng = false;
                            nc = false;
                        } else {
                            ng = true;
                            nc = true;
                        }
                        plugin.players().setNotify(viewer.getUniqueId(), gameBit, ng);
                        plugin.players().setNotify(viewer.getUniqueId(), flag, nc);
                    }
                }
                refresh();
            });
        }
        set(31, plugin.icons().of(Material.ARROW, "gui.common.back"), e -> new HubMenu(plugin, viewer).open());
    }
}
