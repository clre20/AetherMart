package clre20.aetherMart.discord;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * AetherMart 跟 DiscordLink 之間唯一的接口。介面本身不引用 DiscordLink 或 JDA 的類別，
 * 實作放在 discord.link 套件，只有伺服器裝了 DiscordLink 時才會載入。
 */
public interface DiscordPort {

    /** DiscordLink 已啟用。 */
    boolean available();

    /** 機器人已連線。 */
    boolean ready();

    boolean linked(UUID player);

    /** 在 DiscordLink 的免驗證名單上。 */
    boolean bypassed(UUID player);

    Optional<String> discordId(UUID player);

    CompletableFuture<SendOutcome> direct(UUID player, OutMessage message);

    CompletableFuture<SendOutcome> channel(String channelId, OutMessage message);

    /** 目前用的 API：result（1.12.1 起，有失敗原因）或 legacy（舊版，只有成功與否）。 */
    String mode();
}
