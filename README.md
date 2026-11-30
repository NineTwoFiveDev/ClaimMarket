# ClaimMarket

GUI auction house and escrowed buy orders for Paper, Purpur and Folia, with optional
[ClaimMe](https://github.com/NineTwoFiveDev/ClaimMe) land perks.

- **Auction house** (`/ah`): list the item in your hand with a price and duration, browse by category,
  search and sort, and collect sales and expired items from your collection bin.
- **Buy orders** (`/orders`): ask for an item and quantity at a price per item. The money is held in
  escrow and paid out as other players deliver.
- **ClaimMe** (optional): tax discounts and extra listing slots by claimed land, or require players to
  stand in a claim to trade.

Requires Java 21 and Minecraft 1.21.4 or newer. Vault and an economy plugin are needed for trading.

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
| `economy` | Vault gateway, `EscrowService` and `EscrowHold` (exactly-once take/refund), `MarketPricing`. |
| `hook/claimme` | ClaimMe soft hook and `ClaimPerks` (claim rules, tax discounts, bonus listings). |
| `storage` | `MarketRepository` and its async HikariCP SQL implementation for SQLite, MySQL and MariaDB: schema migrations and atomic, version-checked trade operations. |
| `service` | `TradeService` (escrow, then database, then capture or refund), `PayoutProcessor` (claim-then-pay of pending earnings and refunds) and `MarketMaintenance` (expiry sweep, bin purge). |
| `gui` | Chest menus: `AuctionHouseGui`, `CreateListingGui`, `BuyOrdersGui`, `CollectionBinGui`, `ConfirmGui`, on a `Menu`/`PagedMenu` base with a locking `MenuListener`, `ClickGuard` and chat prompts. |
| `command` | Commands. |
| `util` | Platform detection, duration parsing, numbered permission limits. |

Later phases add `storage`, `gui` and `listener`.

`src/claimmeApi` is a compile-only copy of ClaimMe's public API (ClaimMe is not on a Maven repository). It is
never packaged; the installed ClaimMe provides those classes at runtime.

## Threading rules

Nothing calls `Bukkit.getScheduler()` except `PaperTaskScheduler`. Work goes through `TaskScheduler`:
database and file I/O on `runAsync`, anything touching a player (inventory, messages) on `runAtEntity`
or `supplyAtEntity`, blocks on `runAtLocation`, and world-independent work on `runGlobal`.
