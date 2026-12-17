# AetherMart

AetherMart 是一個 Paper 伺服器用的綜合商店插件：系統商店與玩家拍賣場放在同一套箱子介面裡，支援 Vault 預設幣，以及 VaultBank 或 ExcellentEconomy 的特殊幣，並透過 [DiscordLink](https://github.com/clre20/Discord-link) 共用機器人服務，把每一筆交易做成 PDF 明細私訊給玩家、每日彙整送到管理員頻道（不需重複連線與開啟 JDA 線程）。

玩家只需要記住 `/mart`，其他所有操作都在介面裡完成；基岩版玩家（Geyser）一樣使用箱子介面。

> **版本檢查提示**：若伺服器有安裝 [HttpHub](https://github.com/clre20/HttpHub)，本插件自動由 HttpHub 集中處理版本檢查與管理員登入通知，避免各插件自開連線與背景執行緒。

## 功能特性

- **系統商店**
  - **分類與商品**：管理員在遊戲內點自己背包的物品就能上架，完整保留 NBT，背包裡的物品不會被拿走。
  - **多幣別定價**：每個商品可選預設幣或特殊幣定價。
  - **購買上限**：每個商品可設定每日／每週／累計／不限的每人上限，重置時間可設定。
  - **促銷排程**：在箱子介面新增促銷，開始時間預設「現在」，結束時間一鍵選 1 小時～30 天，也可輸入 `11/1`、`11/1 20:00` 或 `3d` 這類簡短格式；可打折（%）或直接設定促銷價，時段不可重疊。
  - **稅率與最低售價**：在 `shop.yml` 依幣別分開設定，稅由買家另付。
- **玩家拍賣**
  - **整包拍賣**：每筆拍賣是一個 27 格的小箱子空間，整包一起賣。
  - **一口價或競標**：賣家自選模式、幣別（管理員可限制）、價格與拍賣時間；時間按鈕左鍵直接循環切換預設選項（5 分鐘～7 天，可在 `auction.yml` 設定），也能用「自訂時間」輸入。
  - **出價不先扣款**：出價只檢查餘額（含稅），落槌成交時才扣款；每次至少加價 5%（可設定）。
  - **每次加價由賣家決定**：建立競標時可選「每次加價」：不限（照百分比規則）、10、100、1000 或自訂金額；選項可在 `auction.yml` 的 `bidding.raise-presets` 設定。
  - **快速出價**：出價介面可直接點「出最低價」或「+10／+100／+1000」（以目前最高價為基準），點完會先確認一次；也能自訂金額。
  - **落槌制**：結束時間到後每 5 分鐘敲一槌，有人加價就重新起算，第 3 槌成交（皆可設定）。
  - **違約處理**：得標者付不出錢時，禁止在 AetherMart 買賣 N 天，並處以得標價 X% 的罰金（系統回收）；不夠扣的部分記為欠款，付清前不能交易（下次交易自動扣款）；拍賣改由上一位出價者以他自己的出價成交。
  - **領取箱**：買到、得標、退回的物品一律進領取箱，不會掉在地上；收入與退款直接存入對應貨幣帳戶，只有入帳失敗才放進領取箱。
  - **領取不會重複**：領取時先從資料庫移除（或扣減）這筆紀錄，成功後才發放；背包只放得下一部分時只領那部分，其餘留在領取箱；發放時背包已滿、入帳失敗或玩家離線，沒發出去的會重新放回領取箱。「全部領取」一筆完成才領下一筆。關服或重載時，已從資料庫移除但還沒發出去的領取會先寫回領取箱。
  - **禁止販售**：管理員在介面中點物品加入，比對完整 NBT，連潛影盒、束口袋裡的物品也會檢查。
  - **依標籤禁止上架**（1.9.0）：`auction.yml` 的 `banned-tags` 只看物品標籤（例如 `vaultbank:kind`），序號、批號不影響判斷；預設禁止 VaultBank 的硬幣、鈔票、支票、兌換券上架。潛影盒、束口袋裡的也會擋，束口袋包太多層直接禁止。
  - **防止用拍賣轉移物品**（1.9.0）：一口價上架後 `buy-delay`（預設 5 分鐘）才開始販售，這段時間大家都看得到，低價掛單容易被別人搶走。
  - **可疑交易標記**（1.9.0）：低價且上架後很快成交、或同一對買賣重複低價成交，會列在每日彙整 PDF 的「可疑交易」；不通知、不擋交易。
  - **休市與強制下架**：休市期間不能上架、購買或出價；強制下架時物品退回賣家，出價者都不會被扣款。
  - **管理員立即結算與改時間**：可跳過剩餘時間與落槌立即成交，或用 `+30m`／`-10m`／`1h` 延長、縮短、重設結束時間；賣家與出價者都會收到通知。
- **拍賣通知（遊戲內＋Discord）**
  - **快結束提醒**：拍賣結束前（預設 1 分鐘，可設定）提醒賣家與所有出價者。
  - **出價被超越**：即時提醒並附上再出價的最低金額。
  - **管理員操作**：立即結算、強制下架、調整時間時通知相關的賣家與出價者。
  - **新拍賣上架**：在遊戲內通知其他線上玩家，並可發卡片到 Discord 公開頻道（`discord.market.channel-id`）；同一位賣家有冷卻時間防洗頻。
  - **玩家自己決定**：個人設定裡每種通知都能分別開關遊戲內與 Discord（全開 → 只遊戲內 → 只 Discord → 全關）。
- **Discord 通知（透過 DiscordLink 共用機器人）**
  - **個人私訊 PDF**：購買、得標、賣出、上架、下架、流標、被超過、違約都會產生一份 PDF 明細；玩家可在個人設定頁逐項開關（違約通知無法關閉）。
  - **每日收據**：系統商店購買、拍賣購買、得標、賣出不再一筆一則，改在每日結算時間每人寄一則，附當天所有收據合併的 PDF；結算時一位一位產生、間隔寄出，不會在結算時間一次處理完（可在 `discord.personal.daily-receipts` 關閉，改回即時）。
  - **管理員頻道**：每筆交易與拍賣上架的即時卡片（可關閉）＋每日結算時間送出每日彙整 PDF。
  - **尖峰合併與限速**：通知排隊慢慢送，佇列過長時同一人的通知合併成一則，避免卡住或被 Discord 限流。
  - **共用機器人與綁定查詢**：全面介接 [DiscordLinkAPI](https://github.com/clre20/Discord-link)，直接使用伺服器現有的 Discord 機器人連線發送私訊（含 PDF 附件）、頻道訊息與即時查詢綁定，大幅瘦身 12MB+ 並節省 15 條背景執行緒。
  - **綁定檢查**：可設定未綁定 Discord 時不能購買或上架。
- **PDF 明細**
  - 繁中、簡中、英文都能正確顯示（內建 Noto Sans TC／SC 字型）。
  - 有自訂名稱的物品顯示該名稱，其他物品顯示原版翻譯，並列出附魔與耐久。
  - 左下角依類型蓋上不同顏色的印章；所有文字、伺服器名稱、顏色、字型都在 `pdf.yml` 設定。
  - 每日彙整 PDF 本機保存 90 天（可設定），過期自動刪除。
- **送出按鈕會說明原因**：建立拍賣、購買、商品設定、新增促銷的確認按鈕只有能送出時才是綠色；不能送出時變紅色，並列出原因（例如尚未綁定 Discord、餘額不足、還沒設定價格）。
- **交易結果畫面**：購買、出價、上架成功後切到結果畫面，顯示支付金額、餘額、物品去向，不用在聊天室找訊息。
- **全方位紀錄**：所有交易、管理操作、Discord 傳送結果都寫入 `logs/` 下的 .log，依天數或大小自動壓縮，並依保留天數與總大小清理。
- **多語言**：`config.yml` 的 `language` 可選 `zh_tw`、`zh_cn`、`en_us`；換語言後重載，舊的 `messages.yml`、`pdf.yml` 會自動備份並以新語言重建。
- **資料庫**：預設 SQLite（`data.db`），可在 `config.yml` 的 `database` 改用 MySQL；換類型後啟動時會先升級舊資料庫，再自動把資料搬過去（新的是空的才搬，舊資料保留當備份）。MySQL 斷線時，寫入失敗後下一次存取會立即重新連線；商店設定寫入失敗時，會在下次定時存檔重寫。
- **設定檔自動補齊**：啟動與重載時自動補上缺少的項目，保留你原本的值與註解；改版時，你沒改過的訊息會自動換成新版文字。
- **介面簽署**：所有介面都使用自訂 `InventoryHolder`（`getPlugin()`、`getMenuId()`）並在物品寫入 PDC `aethermart:gui`，方便其他插件（例如 Item-lock）辨識。
- **集中版本檢查**：若有安裝 [HttpHub](https://github.com/clre20/HttpHub)，自動向 HttpHub 登記集中更新檢查；未安裝時由 AetherMart 自己檢查。

## 指令與權限

| 指令 | 說明 | 執行者 | 權限節點 | 預設 |
| --- | --- | --- | --- | --- |
| `/aethermart`（別名 `/mart`） | 打開分流介面（系統商店、玩家拍賣、個人設定） | 玩家 | `aethermart.use` | 所有人 |
| `/mart shop` | 直接打開系統商店 | 玩家 | `aethermart.use` | 所有人 |
| `/mart auction` | 直接打開玩家拍賣 | 玩家 | `aethermart.use` | 所有人 |
| `/mart help` | 顯示說明（只列出有權限的指令） | 玩家／後台 | `aethermart.help` | 所有人 |
| `/mart version` | 顯示版本並檢查更新 | 玩家／後台 | `aethermart.version` | OP |
| `/mart reload` | 重新載入並補齊所有設定檔 | 玩家／後台 | `aethermart.reload` | OP |
| `/mart admin` | 打開管理介面 | 玩家 | `aethermart.admin.use` | OP |
| `/mart admin auction` | 拍賣管理（強制下架、立即結算、調整時間、休市、禁止販售、受罰名單） | 玩家 | `aethermart.admin.auction` | OP |
| `/mart admin settle <編號>` | 立即結算拍賣：有人出價就跳過剩餘時間與落槌、馬上向最高出價者扣款；沒人買就直接退回賣家 | 玩家／後台 | `aethermart.admin.auction` | OP |
| `/mart admin time <編號> <+30m／-10m／1h>` | 調整拍賣結束時間：`+` 延長、`-` 縮短、不加符號 = 從現在起還剩多久（落槌與結算中不能改） | 玩家／後台 | `aethermart.admin.auction` | OP |
| `/mart admin shop` | 商店管理（分類、上架、編輯、下架、促銷） | 玩家 | `aethermart.admin.shop` | OP |
| `/mart admin log [玩家]` | 交易紀錄 | 玩家 | `aethermart.admin.log` | OP |
| — | 建立拍賣 | 玩家 | `aethermart.auction.sell` | 所有人 |
| — | 同時上架數量加碼為 n 筆 | 玩家 | `aethermart.limit.<n>` | — |
| — | 全部權限 | — | `aethermart.*` | OP |

## 使用範例

### 1. 安裝

```bash
# 需求：Paper 1.21.x ～ 26.x、Java 21+、Vault 與一個經濟插件（缺少時後台會說明缺什麼）
# 選用：VaultBank 或 ExcellentEconomy（特殊幣）、DiscordLink（Discord 綁定）
plugins/
├── AetherMart-x.y.z.jar
├── Vault.jar
└── VaultBank.jar
```

### 2. 設定特殊幣

```yaml
# config.yml
currencies:
  penguin:
    type: vaultbank
    id: "penguin"     # VaultBank 的幣種 ID（VaultBank config.yml 的 currencies）
    name: "企鵝幣"
    unit: "企鵝幣"
  special:
    type: excellenteconomy
    id: "gems"        # ExcellentEconomy 裡的貨幣 ID
    name: "寶石"
    unit: "寶石"
```

### 3. 上架系統商店商品

```bash
/mart admin shop
# 新增分類 → 商品列表 → 點自己背包的物品 → 設定價格、幣別、上限 → 儲存
```

### 4. 啟用 Discord 通知（透過 DiscordLink）

```yaml
# config.yml
discord:
  admin:
    channel-id: "123456789012345678"
    daily-summary:
      time: "00:00"
```
> 註：Discord 機器人 Token 與連線由 DiscordLink 統一管理，AetherMart 透過 DiscordLinkAPI 自動共用連線，無須重複填寫 Token。
> 建議使用 DiscordLink **1.12.1 以上**：發送失敗時會依原因處理（對方關閉私訊、頻道不存在、沒有權限會直接放棄，連線問題會重試），每日彙整送不出去時後台也會顯示原因。舊版 DiscordLink 仍可使用，但看不到失敗原因。沒裝 DiscordLink 時 AetherMart 照常運作，只是不發 Discord 通知。

### 5. 玩家建立拍賣

```bash
/mart
# 玩家拍賣 → 建立拍賣 → 放入物品 → 選模式、幣別、價格、時間 → 確認上架
```

## 設定檔

| 檔案 | 說明 |
| --- | --- |
| `config.yml` | 語言、時區、幣別、聊天輸入、Discord、紀錄、更新檢查等通用設定 |
| `shop.yml` | 系統商店稅率、最低售價、購買上限重置時間、數量按鈕 |
| `auction.yml` | 拍賣可用幣別、稅率、最低售價、拍賣時間（預設最短 5 分鐘）、上架數量、加價幅度、落槌、違約懲罰 |
| `messages.yml` | 所有聊天訊息、介面標題、物品名稱與說明、Discord 卡片文字 |
| `pdf.yml` | PDF 上所有文字、伺服器名稱、主題與印章顏色、字型 |
| `data/shop-items.yml` | 商店分類與商品（由遊戲內介面管理） |

## 授權

AetherMart 以 [GNU General Public License v3.0](LICENSE) 發布。

插件 jar 內含以下第三方元件，各自依其授權條款使用；授權全文與 NOTICE 放在 jar 的 `META-INF/licenses/`。

| 元件 | 授權 |
| --- | --- |
| Apache PDFBox、FontBox、pdfbox-io、Apache Commons Logging | Apache License 2.0 |
| Noto Sans TC／SC | SIL Open Font License 1.1 |

---

# AetherMart

AetherMart is an all-in-one shop plugin for Paper servers: a system shop and a player auction house share one chest UI, with the Vault default currency plus special currencies from VaultBank or ExcellentEconomy. Through the shared bot service of [DiscordLink](https://github.com/clre20/Discord-link), every trade becomes a PDF receipt sent to the player by DM, and a daily summary goes to an admin channel (no second bot connection or JDA threads needed).

Players only need to remember `/mart`; everything else happens in the menus. Bedrock players (Geyser) use the same chest UI.

> **Update Checker**: When [HttpHub](https://github.com/clre20/HttpHub) is installed, update checks and admin join notices are handled centrally by HttpHub, so each plugin doesn't open its own connections and background threads.

## Features

- **System shop**
  - **Categories and products**: admins click an item in their own inventory to list it. The full NBT is kept and the item is not taken.
  - **Per-product currency**: price each product in the default currency or a special currency.
  - **Purchase limits**: daily, weekly, total or unlimited per player, with configurable reset times.
  - **Scheduled promotions**: add a promotion in a chest menu; the start defaults to "now" and the end is one click (1 hour to 30 days), or type a short format such as `11/1`, `11/1 20:00` or `3d`. Percentage discounts or a fixed sale price, with no overlapping periods.
  - **Tax and minimum price** per currency in `shop.yml`; the buyer pays the tax on top.
- **Player auctions**
  - **Bundle listings**: each listing is a 27-slot box sold as a whole.
  - **Bid step and quick bids**: sellers can set a bid step when creating an auction (no limit = the percentage rule, 10, 100, 1000 or a custom amount; presets in `bidding.raise-presets`). Bidders get a bid menu with "bid the minimum", "+10 / +100 / +1000" on top of the current highest bid (with a confirmation) and a custom amount.
  - **Buy now or bidding**: sellers choose the mode, currency (admins can restrict it), price and duration. Left-click the duration button to cycle through presets (5 minutes to 7 days, set in `auction.yml`), or use "Custom duration" to type one.
  - **Admin settle now and retime**: admins can close an auction right away (skipping the remaining time and knocks) or extend, shorten or reset its end time with `+30m` / `-10m` / `1h`; the seller and bidders are notified.
  - **Auction notices (in-game + Discord)**: ending-soon reminders (1 minute before by default), instant outbid notices with the next minimum bid, admin action notices, and new-listing notices in chat plus an optional public Discord channel (`discord.market.channel-id`) with a per-seller cooldown. Players choose in-game, Discord, both or neither for each notice in their settings.
  - **No charge at bid time**: bids only check the balance (including tax); money is taken when the hammer falls. Each bid must raise the price by at least 5% (configurable).
  - **Knock-down**: after the end time the hammer knocks every 5 minutes; a new bid restarts the count and the 3rd knock sells (all configurable).
  - **Payment default**: a winner who can't pay is banned from trading on AetherMart for N days and fined X% of the winning bid (the fine goes to the system). Any unpaid part becomes debt, which blocks trading until paid (it's taken automatically at the next trade). The auction goes to the previous bidder at their own bid.
  - **Claim box**: bought, won and returned items always go to the claim box and are never dropped. Income and refunds go straight into the currency account; only failed deposits wait in the claim box.
  - **No double claims**: a claim first removes (or reduces) the entry in the database and only then hands it out; if only part fits in the inventory, only that part is claimed and the rest stays in the claim box; anything that can't be delivered (full inventory, failed deposit, player left) goes back into the claim box. "Claim all" finishes one entry before starting the next. On shutdown or reload, claims already removed from the database but not yet handed out are written back to the claim box first.
  - **Banned items**: admins click items in the menu to ban them, matched on full NBT, including items inside shulker boxes and bundles.
  - **Ban by tag** (1.9.0): `banned-tags` in `auction.yml` checks only an item's tag (for example `vaultbank:kind`), so serial or batch numbers don't matter; by default VaultBank coins, notes, cheques and vouchers can't be listed. Items inside shulker boxes and bundles are checked too, and overly nested bundles are refused.
  - **No transfers through the auction house** (1.9.0): fixed-price listings go on sale `buy-delay` (5 minutes by default) after listing; everyone can see them in the meantime, so a cheap listing is easy for others to grab.
  - **Suspicious trade marking** (1.9.0): a low-price sale bought soon after listing, or repeated low-price sales between the same pair, is listed under "Suspicious trades" in the daily PDF; no notice is sent and trades are not blocked.
  - **Market pause and force removal**: while paused, nobody can list, buy or bid. Force-removed items return to the seller and no bidder is charged.
- **Discord notices (through DiscordLink's shared bot)**
  - **Personal DMs with a PDF** for purchases, wins, sales, listings, removals, expiries, outbids and penalties. Players can toggle each type in their settings (penalty notices can't be turned off).
  - **Daily receipts**: shop purchases, auction purchases, wins and sales aren't sent one by one; at the settlement time each player gets one DM with a combined PDF of the day's receipts. Players are processed one at a time with a gap, so the settlement time isn't a spike (`discord.personal.daily-receipts` turns this off and goes back to instant notices).
  - **Admin channel**: a card for every trade and new auction listing (optional) and a daily summary PDF at the settlement time.
  - **Peak merging and rate limiting**: notices are queued and sent gradually; when the queue grows, a player's notices are merged into one, so nothing stalls or hits Discord's rate limits.
  - **Shared bot and link lookups**: uses [DiscordLinkAPI](https://github.com/clre20/Discord-link) to send DMs (with PDF attachments) and channel messages and to look up links over the server's existing Discord bot connection, which saves 12 MB+ and 15 background threads.
  - **Link check**: buying or listing can require a linked Discord account.
- **PDF receipts**
  - Traditional Chinese, Simplified Chinese and English all display correctly (Noto Sans TC / SC bundled).
  - Items with a custom name show that name; other items use the vanilla translation, with enchantments and durability.
  - A coloured stamp per receipt type in the bottom left; every text, the server name, colours and fonts are set in `pdf.yml`.
  - Daily summary PDFs are kept locally for 90 days (configurable) and deleted after that.
- **Submit buttons explain themselves**: the confirm buttons for listing, buying, product settings and promotions are green only when the action can go through; otherwise they turn red and list the reasons (Discord not linked, not enough money, no price set, and so on).
- **Result screen**: after a purchase, bid or listing goes through, a result screen shows what was paid, your balance and where the items went, so you don't have to look for it in chat.
- **Full activity log**: every trade, admin action and Discord delivery result is written to `.log` files under `logs/`, compressed by day or size and cleaned up by retention days and total size.
- **Languages**: `language` in `config.yml` can be `zh_tw`, `zh_cn` or `en_us`; after switching and reloading, the old `messages.yml` and `pdf.yml` are backed up and rebuilt in the new language.
- **Database**: SQLite by default (`data.db`), or MySQL under `database` in `config.yml`; after switching types, the old database is upgraded on start and its data copied over (only into an empty database; the old data is kept as a backup). If the MySQL connection drops, the next access after a failed write reconnects right away; if saving shop settings fails, they are written again at the next scheduled save.
- **Config auto-fill**: missing keys are added on start and reload, keeping your values and comments; on upgrades, messages you never edited are replaced with the new wording.
- **Menu signature**: every menu uses a custom `InventoryHolder` (`getPlugin()`, `getMenuId()`) and menu items carry the PDC key `aethermart:gui`, so other plugins such as Item-lock can recognise them.
- **Central update checks**: with [HttpHub](https://github.com/clre20/HttpHub) installed, the update check is registered with HttpHub; otherwise AetherMart checks on its own.

## Commands & Permissions

| Command | Description | Executor | Permission Node | Default |
| --- | --- | --- | --- | --- |
| `/aethermart` (alias `/mart`) | Open the main menu (system shop, player auctions, personal settings) | Player | `aethermart.use` | Everyone |
| `/mart shop` | Open the system shop | Player | `aethermart.use` | Everyone |
| `/mart auction` | Open player auctions | Player | `aethermart.use` | Everyone |
| `/mart help` | Show help (only commands you can use) | Player / Console | `aethermart.help` | Everyone |
| `/mart version` | Show the version and check for updates | Player / Console | `aethermart.version` | OP |
| `/mart reload` | Reload and fill in all config files | Player / Console | `aethermart.reload` | OP |
| `/mart admin` | Open the admin menu | Player | `aethermart.admin.use` | OP |
| `/mart admin auction` | Manage auctions (force removal, settle now, change end time, pause, banned items, penalised players) | Player | `aethermart.admin.auction` | OP |
| `/mart admin settle <id>` | Settle an auction now: with bids it skips the remaining time and knocks and charges the highest bidder; without a buyer it ends and returns the items | Player / Console | `aethermart.admin.auction` | OP |
| `/mart admin time <id> <+30m/-10m/1h>` | Change an auction's end time: `+` extends, `-` shortens, no sign = that much time left from now (not while knocking or settling) | Player / Console | `aethermart.admin.auction` | OP |
| `/mart admin shop` | Manage the shop (categories, listing, editing, removal, promotions) | Player | `aethermart.admin.shop` | OP |
| `/mart admin log [player]` | Trade log | Player | `aethermart.admin.log` | OP |
| — | Create auctions | Player | `aethermart.auction.sell` | Everyone |
| — | Raise the listing limit to n | Player | `aethermart.limit.<n>` | — |
| — | All permissions | — | `aethermart.*` | OP |

## Usage Examples

### 1. Install

```bash
# Requires Paper 1.21.x to 26.x, Java 21+, Vault and an economy plugin (the console says what's missing)
# Optional: VaultBank or ExcellentEconomy (special currencies), DiscordLink (Discord links)
plugins/
├── AetherMart-x.y.z.jar
├── Vault.jar
└── VaultBank.jar
```

### 2. Set up special currencies

```yaml
# config.yml
currencies:
  penguin:
    type: vaultbank
    id: "penguin"     # VaultBank currency ID (currencies in VaultBank's config.yml)
    name: "Penguin coin"
    unit: "penguin coins"
  special:
    type: excellenteconomy
    id: "gems"        # currency ID in ExcellentEconomy
    name: "Gems"
    unit: "gems"
```

### 3. Add a shop product

```bash
/mart admin shop
# New category → product list → click an item in your inventory → set price, currency, limit → Save
```

### 4. Enable Discord notices (through DiscordLink)

```yaml
# config.yml
discord:
  admin:
    channel-id: "123456789012345678"
    daily-summary:
      time: "00:00"
```
> The bot token and connection are managed by DiscordLink; AetherMart shares that connection through DiscordLinkAPI, so no token is needed here.
> DiscordLink **1.12.1 or newer** is recommended: failed sends are handled by reason (closed DMs, missing channels and missing permissions are dropped, connection problems are retried), and the console shows why a daily report could not be delivered. Older DiscordLink versions still work but give no failure reason. Without DiscordLink, AetherMart runs normally and simply sends no Discord notices.

### 5. Players create auctions

```bash
/mart
# Player auctions → Create auction → put in items → choose mode, currency, price, duration → Confirm
```

## Configuration Files

| File | Contents |
| --- | --- |
| `config.yml` | Language, time zone, currencies, chat input, Discord, logs, update checks and other general settings |
| `shop.yml` | Shop tax, minimum price, limit reset times, quantity buttons |
| `auction.yml` | Allowed currencies, tax, minimum price, duration (minimum 5 minutes by default), listing limit, bid raise, knocks, penalties |
| `messages.yml` | Every chat message, menu title, item name and lore, Discord card text |
| `pdf.yml` | Every PDF text, server name, theme and stamp colours, fonts |
| `data/shop-items.yml` | Shop categories and products (managed in game) |

## License

AetherMart is released under the [GNU General Public License v3.0](LICENSE).

The plugin jar bundles the following third-party components, each used under its own licence; the licence texts and NOTICE files are in `META-INF/licenses/` inside the jar.

| Component | License |
| --- | --- |
| Apache PDFBox, FontBox, pdfbox-io, Apache Commons Logging | Apache License 2.0 |
| Noto Sans TC / SC | SIL Open Font License 1.1 |
