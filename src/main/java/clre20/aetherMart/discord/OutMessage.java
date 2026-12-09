package clre20.aetherMart.discord;

import java.awt.Color;
import java.util.List;

/**
 * 要送到 Discord 的一則訊息（不含任何 JDA 類別，沒裝 DiscordLink 時也能載入）。
 *
 * @param title       嵌入標題；title 與 description 都是 null 時不帶嵌入（只送附件）
 * @param description 嵌入內文
 * @param color       嵌入顏色
 * @param footer      嵌入頁尾
 * @param files       附件
 */
public record OutMessage(String title, String description, Color color, String footer, List<Attachment> files) {

    public OutMessage {
        files = files == null ? List.of() : List.copyOf(files);
    }

    /** 只有附件、沒有嵌入的訊息（分檔時第二個以後的檔案用）。 */
    public static OutMessage fileOnly(Attachment file) {
        return new OutMessage(null, null, null, null, List.of(file));
    }

    public boolean hasEmbed() {
        return title != null || description != null;
    }

    /** 一個附件。 */
    public record Attachment(String name, byte[] data) {
    }
}
