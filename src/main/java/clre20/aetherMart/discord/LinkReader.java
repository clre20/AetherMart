package clre20.aetherMart.discord;

import clre20.aetherMart.AetherMart;
import org.bukkit.entity.Player;

import java.util.Optional;
import java.util.UUID;

/** 讀取 DiscordLink 的綁定資料（DiscordLink 的記憶體快取，不碰硬碟）。 */
public final class LinkReader {

    private final AetherMart plugin;

    public LinkReader(AetherMart plugin) {
        this.plugin = plugin;
    }

    private DiscordPort port() {
        return plugin.bot().port();
    }

    public boolean available() {
        DiscordPort p = port();
        return p != null && p.available();
    }

    /** 主執行緒：能否交易（依 config 的 require-link）。 */
    public boolean allowed(Player p, boolean buying) {
        boolean required = buying ? plugin.config().requireLinkBuy : plugin.config().requireLinkSell;
        if (!required) {
            return true;
        }
        if (!available()) {
            return false;
        }
        UUID id = p.getUniqueId();
        return isLinked(id) || (plugin.config().allowBypass && port().bypassed(id));
    }

    public boolean isLinked(UUID id) {
        DiscordPort p = port();
        return p != null && p.linked(id);
    }

    public Optional<String> discordId(UUID id) {
        DiscordPort p = port();
        return p == null ? Optional.empty() : p.discordId(id);
    }
}
