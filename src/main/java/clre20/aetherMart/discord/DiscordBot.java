package clre20.aetherMart.discord;

import clre20.aetherMart.AetherMart;
import clre20.aetherMart.config.ConsoleText;
import org.bukkit.Bukkit;

import java.util.logging.Level;

/**
 * Discord 機器人通道：一律透過 DiscordLink 共用的機器人，AetherMart 自己不連線。
 * 沒裝 DiscordLink 時 port 為 null，不會載入任何 DiscordLink／JDA 類別。
 */
public final class DiscordBot {

    private final DiscordPort port;

    public DiscordBot(AetherMart plugin) {
        this.port = connect(plugin);
    }

    private static DiscordPort connect(AetherMart plugin) {
        if (Bukkit.getPluginManager().getPlugin("DiscordLink") == null) {
            plugin.getLogger().info(ConsoleText.t("discord-link-missing"));
            return null;
        }
        try {
            DiscordPort p = new clre20.aetherMart.discord.link.LinkPort(plugin);
            plugin.getLogger().info(ConsoleText.t("result".equals(p.mode()) ? "discord-link-mode-result" : "discord-link-mode-legacy"));
            return p;
        } catch (LinkageError | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, ConsoleText.t("discord-link-incompatible"), e);
            return null;
        }
    }

    /** 有 DiscordLink 可用（不一定已連線）。 */
    public boolean configured() {
        return port != null && port.available();
    }

    /** 機器人已連線，可以發送。 */
    public boolean ready() {
        return port != null && port.ready();
    }

    /** 沒裝 DiscordLink 時為 null。 */
    public DiscordPort port() {
        return port;
    }
}
