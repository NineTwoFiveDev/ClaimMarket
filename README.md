# ClaimMarket

GUI auction house and escrowed buy orders for Paper, Purpur and Folia, with optional
[ClaimMe](https://github.com/NineTwoFiveDev/ClaimMe) land perks.

- **Auction house** (`/ah`): list the item in your hand with a price and duration, browse by category,
  search and sort, and collect sales and expired items from your collection bin.
- **Buy orders** (`/orders`): ask for an item and quantity at a price per item. The money is held in
  escrow and paid out as other players deliver.
- **ClaimMe** (optional): tax discounts and extra listing slots by claimed land, or require players to
  stand in a claim to trade.
- **NineTwoFivePermissions** (optional): listing and order limits from meta set with `/perm`.

Requires Java 21 and Minecraft 1.21.4 or newer. NineTwoFiveBanking is needed for trading.

## Commands

| Command | What it does |
| --- | --- |
| `/ah` | Auction house. `/ah sell [price] [duration]` sells the held item, `/ah search <text>`, `/ah listings` (yours), `/ah bin`. |
| `/market` | Hub menu with every part of the market. |
| `/orders` | Buy order board. `/orders create <item\|hand> <amount> <price-each> [duration]`, `/orders mine`. |
| `/claimmarketadmin` | `reload`, `version`, `payouts` (pay queued earnings and refunds now). |

Admins with `claimmarket.admin.remove` press Q on a listing or order in the menus to remove it; the item or
unspent money goes back to its owner.

Limits: `claimmarket.listings.<n>` and `claimmarket.orders.<n>` (`unlimited` also works), or with
NineTwoFivePermissions the meta keys `claimmarket.listings` and `claimmarket.orders`, which replace the configured
limit (`/perm group vip meta set claimmarket.listings 25`). Bypasses:
`claimmarket.bypass.cooldown`, `claimmarket.bypass.fees`, `claimmarket.bypass.claim`.

## Placeholders

`%claimmarket_listings%`, `%claimmarket_listings_max%`, `%claimmarket_orders%`, `%claimmarket_orders_max%`,
`%claimmarket_bin%`. Counts are cached for up to 30 seconds so placeholders never wait on the database.

## Build

```bash
./gradlew build          # tests + build/libs/ClaimMarket-<version>.jar
./gradlew runServer      # Paper dev server with the plugin
./gradlew runFolia       # Folia dev server, to test region threading
```

## Layout

| Package | Contents |
| --- | --- |
| `scheduler` | `TaskScheduler` with Folia and Paper implementations. The only code that schedules tasks. |
| `config` | BoostedYAML loading, typed `MarketSettings`, and the MiniMessage `MessageService`. |
| `model` | Immutable `Listing`, `BuyOrder`, `TransactionRecord`, `BinEntry`, `ItemSnapshot`, and `Money` arithmetic. |
| `economy` | NineTwoFiveBanking gateway, `EscrowService` and `EscrowHold` (exactly-once take/refund), `MarketPricing`. |
| `hook/claimme` | ClaimMe soft hook and `ClaimPerks` (claim rules, tax discounts, bonus listings). |
| `hook/permissions` | NineTwoFivePermissions soft hook: limit meta for online and offline players. |
| `storage` | `MarketRepository` and its async HikariCP SQL implementation for SQLite, MySQL and MariaDB: schema migrations and atomic, version-checked trade operations. |
| `service` | `TradeService` (escrow, then database, then capture or refund), `PayoutProcessor` (claim-then-pay of pending earnings and refunds) and `MarketMaintenance` (expiry sweep, bin purge). |
| `gui` | Chest menus: `AuctionHouseGui`, `CreateListingGui`, `BuyOrdersGui`, `CollectionBinGui`, `ConfirmGui`, on a `Menu`/`PagedMenu` base with a locking `MenuListener`, `ClickGuard` and chat prompts. |
| `command` | `/ah`, `/market`, `/orders`, `/claimmarketadmin`. |
| `util` | Platform detection, duration parsing, numbered permission limits. |

| `notification` | `NotificationService`: sale, expiry, delivery and refund notices on join and instantly. |
| `listener` | `JoinListener` for join notices and placeholder counts. |
| `placeholder` | PlaceholderAPI expansion over a non-blocking `MarketStatsCache`. |

`src/claimmeApi` is a compile-only copy of ClaimMe's public API (ClaimMe is not on a Maven repository). It is
never packaged; the installed ClaimMe provides those classes at runtime.

## Threading rules

Nothing calls `Bukkit.getScheduler()` except `PaperTaskScheduler`. Work goes through `TaskScheduler`:
database and file I/O on `runAsync`, anything touching a player (inventory, messages) on `runAtEntity`
or `supplyAtEntity`, blocks on `runAtLocation`, and world-independent work on `runGlobal`.
