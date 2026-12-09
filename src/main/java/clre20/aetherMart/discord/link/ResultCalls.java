package clre20.aetherMart.discord.link;

import clre20.aetherMart.discord.SendOutcome;
import clre20.discordLink.api.DiscordLinkAPI;
import clre20.discordLink.api.SendResult;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.utils.FileUpload;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** DiscordLink 1.12.1 起的 sendXxxResult。另外放一個類別，舊版 DiscordLink 時不會載入。 */
final class ResultCalls {

    private ResultCalls() {
    }

    static CompletableFuture<SendOutcome> direct(Plugin plugin, UUID player, MessageEmbed embed, List<FileUpload> files) {
        return DiscordLinkAPI.sendDirectMessageResult(plugin, player, null, embed, files).thenApply(ResultCalls::map);
    }

    static CompletableFuture<SendOutcome> channel(Plugin plugin, String channelId, MessageEmbed embed, List<FileUpload> files) {
        return DiscordLinkAPI.sendChannelMessageResult(plugin, channelId, null, embed, files).thenApply(ResultCalls::map);
    }

    /** 依原因代碼決定放棄或重試；用名稱比對，DiscordLink 之後新增代碼時一律當作可重試。 */
    static SendOutcome map(SendResult r) {
        if (r == null) {
            return SendOutcome.retry("no result");
        }
        if (r.success()) {
            return SendOutcome.sent();
        }
        String name = r.reason() == null ? "UNKNOWN" : r.reason().name();
        StringBuilder why = new StringBuilder(name);
        if (r.discordCode() != 0) {
            why.append(" (").append(r.discordCode()).append(')');
        }
        if (r.message() != null && !r.message().isBlank()) {
            why.append(": ").append(r.message());
        }
        String reason = why.toString();
        return switch (name) {
            case "NOT_LINKED", "USER_NOT_FOUND", "DM_BLOCKED", "INVALID_CHANNEL_ID", "CHANNEL_NOT_FOUND",
                 "MISSING_PERMISSIONS", "INVALID_MESSAGE" -> SendOutcome.drop(reason);
            case "FILE_TOO_LARGE" -> SendOutcome.tooLarge(reason);
            default -> SendOutcome.retry(reason);
        };
    }
}
