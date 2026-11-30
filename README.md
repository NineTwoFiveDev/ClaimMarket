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
| `command` | Commands. |
| `util` | Platform detection and duration parsing. |

Later phases add `model`, `economy`, `hook/claimme`, `storage`, `gui` and `listener`.

## Threading rules

Nothing calls `Bukkit.getScheduler()` except `PaperTaskScheduler`. Work goes through `TaskScheduler`:
database and file I/O on `runAsync`, anything touching a player (inventory, messages) on `runAtEntity`
or `supplyAtEntity`, blocks on `runAtLocation`, and world-independent work on `runGlobal`.
