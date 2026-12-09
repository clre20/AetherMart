package clre20.aetherMart.discord.link;

import clre20.aetherMart.discord.DiscordPort;
import clre20.aetherMart.discord.OutMessage;
import clre20.aetherMart.discord.SendOutcome;
import clre20.discordLink.api.DiscordLinkAPI;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.utils.FileUpload;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * 透過 DiscordLinkAPI 發送。只有伺服器裝了 DiscordLink 時才會建立這個類別。
 * DiscordLink 1.12.1 起有 sendXxxResult（帶失敗原因），舊版退回只有 Boolean 的方法。
 */
public final class LinkPort implements DiscordPort {

    private final Plugin plugin;
    private final boolean resultApi;
    private volatile boolean bypassBroken;

    public LinkPort(Plugin plugin) {
        this.plugin = plugin;
        this.resultApi = detectResultApi();
    }

    private static boolean detectResultApi() {
        try {
            DiscordLinkAPI.class.getMethod("sendChannelMessageResult", Plugin.class, String.class, String.class, MessageEmbed.class, List.class);
            DiscordLinkAPI.class.getMethod("sendDirectMessageResult", Plugin.class, UUID.class, String.class, MessageEmbed.class, List.class);
            return true;
        } catch (NoSuchMethodException | LinkageError e) {
            return false;
        }
    }

    @Override
    public String mode() {
        return resultApi ? "result" : "legacy";
    }

    @Override
    public boolean available() {
        return DiscordLinkAPI.isAvailable();
    }

    @Override
    public boolean ready() {
        return DiscordLinkAPI.isAvailable() && DiscordLinkAPI.isBotReady();
    }

    @Override
    public boolean linked(UUID player) {
        return DiscordLinkAPI.isAvailable() && DiscordLinkAPI.isLinked(plugin, player);
    }

    @Override
    public Optional<String> discordId(UUID player) {
        return DiscordLinkAPI.isAvailable() ? DiscordLinkAPI.getDiscordId(plugin, player) : Optional.empty();
    }

    /** DiscordLinkAPI 沒有免驗證名單的查詢，改讀它的記憶體快取；版本不合時當作不在名單上。 */
    @Override
    public boolean bypassed(UUID player) {
        if (bypassBroken) {
            return false;
        }
        try {
            Plugin p = Bukkit.getPluginManager().getPlugin("DiscordLink");
            if (p instanceof clre20.discordLink.DiscordLink dl && dl.isEnabled()) {
                var store = dl.store();
                return store != null && store.isBypassed(player);
            }
            return false;
        } catch (LinkageError e) {
            bypassBroken = true;
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public CompletableFuture<SendOutcome> direct(UUID player, OutMessage message) {
        MessageEmbed embed = embed(message);
        List<FileUpload> files = files(message);
        if (resultApi) {
            return ResultCalls.direct(plugin, player, embed, files);
        }
        return DiscordLinkAPI.sendDirectMessage(plugin, player, null, embed, files)
                .thenApply(ok -> ok ? SendOutcome.sent() : SendOutcome.retry("DiscordLink returned false (no reason before 1.12.1)"));
    }

    @Override
    public CompletableFuture<SendOutcome> channel(String channelId, OutMessage message) {
        MessageEmbed embed = embed(message);
        List<FileUpload> files = files(message);
        if (resultApi) {
            return ResultCalls.channel(plugin, channelId, embed, files);
        }
        return DiscordLinkAPI.sendChannelMessage(plugin, channelId, null, embed, files)
                .thenApply(ok -> ok ? SendOutcome.sent() : SendOutcome.retry("DiscordLink returned false (no reason before 1.12.1)"));
    }

    private static MessageEmbed embed(OutMessage m) {
        if (!m.hasEmbed()) {
            return null;
        }
        EmbedBuilder eb = new EmbedBuilder();
        if (m.title() != null) {
            eb.setTitle(cut(m.title(), MessageEmbed.TITLE_MAX_LENGTH));
        }
        if (m.description() != null) {
            eb.setDescription(cut(m.description(), 4000));
        }
        if (m.color() != null) {
            eb.setColor(m.color());
        }
        if (m.footer() != null && !m.footer().isEmpty()) {
            eb.setFooter(cut(m.footer(), MessageEmbed.TEXT_MAX_LENGTH));
        }
        eb.setTimestamp(Instant.now());
        return eb.build();
    }

    private static List<FileUpload> files(OutMessage m) {
        if (m.files().isEmpty()) {
            return null;
        }
        List<FileUpload> out = new ArrayList<>(m.files().size());
        for (OutMessage.Attachment a : m.files()) {
            out.add(FileUpload.fromData(a.data(), a.name()));
        }
        return out;
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
