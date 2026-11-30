package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.storage.Page;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * A menu that shows one page of database rows above a control row.
 *
 * @param <T> the row type
 */
public abstract class PagedMenu<T> extends Menu {

    private int page;
    private Page<T> current = new Page<>(List.of(), 0);
    private boolean clampedOnce;

    /**
     * Creates a paged menu.
     *
     * @param menus  the shared menu services
     * @param viewer the viewer
     */
    protected PagedMenu(@NotNull MenuService menus, @NotNull Player viewer) {
        super(menus, viewer);
    }

    /**
     * Loads one page in the background.
     *
     * @param offset the first row
     * @param limit  rows per page
     * @return the page
     */
    protected abstract @NotNull CompletableFuture<Page<T>> load(int offset, int limit);

    /**
     * Returns the button for one row.
     *
     * @param entry the row
     * @return the button
     */
    protected abstract @NotNull Button entry(@NotNull T entry);

    /**
     * Draws the control row (the bottom row) apart from the page arrows. Inside {@link #draw()}.
     *
     * @param row the control row index
     */
    protected abstract void drawControls(int row);

    @Override
    protected int rows() {
        return menus.settings().gui().rows();
    }

    /**
     * Returns the page size: every slot above the control row.
     *
     * @return the page size
     */
    protected final int pageSize() {
        return (rows() - 1) * 9;
    }

    /** @return the current page, from 0 */
    protected final int page() {
        return page;
    }

    /** @return the number of pages, at least 1 */
    protected final int pages() {
        return Pagination.pageCount(current.total(), pageSize());
    }

    /** @return the rows on the current page */
    protected final @NotNull Page<T> current() {
        return current;
    }

    /**
     * Returns placeholders for {@code <page>} and {@code <pages>}, numbered from 1.
     *
     * @return the placeholders
     */
    protected final @NotNull TagResolver pagePlaceholders() {
        return TagResolver.resolver(
                Placeholder.unparsed("page", Integer.toString(page + 1)),
                Placeholder.unparsed("pages", Integer.toString(pages())));
    }

    @Override
    protected final void start() {
        reload();
    }

    /**
     * Moves to another page and loads it.
     *
     * @param newPage the page, from 0
     */
    protected final void goTo(int newPage) {
        this.page = Math.max(0, newPage);
        this.clampedOnce = false;
        menus.playPage(viewer);
        reload();
    }

    /**
     * Sets the page without loading it, for state changes followed by {@link #open()}.
     *
     * @param newPage the page, from 0
     */
    protected final void setPage(int newPage) {
        this.page = Math.max(0, newPage);
        this.clampedOnce = false;
    }

    /**
     * Reloads the current page from the database, then shows it.
     */
    protected final void reload() {
        int requested = page;
        await(load(Pagination.offset(requested, pageSize()), pageSize()), loaded -> {
            int clamped = Pagination.clamp(requested, loaded.total(), pageSize());
            if (clamped != requested && !clampedOnce) {
                // Rows sold or expired while the player browsed; step back to the last page that exists.
                clampedOnce = true;
                page = clamped;
                reload();
                return;
            }
            clampedOnce = false;
            current = loaded;
            if (takeOpenRequest() || isViewing()) {
                show();
            }
        });
    }

    @Override
    protected final void draw() {
        List<T> items = current.items();
        for (int i = 0; i < items.size() && i < pageSize(); i++) {
            set(i, entry(items.get(i)));
        }
        int row = rows() - 1;
        if (page > 0) {
            set(slot(row, 0), new Button(Icons.icon(Material.ARROW,
                    menus.messages().component("gui.controls.previous-page")), click -> goTo(page - 1)));
        }
        if (page + 1 < pages()) {
            set(slot(row, 8), new Button(Icons.icon(Material.ARROW,
                    menus.messages().component("gui.controls.next-page")), click -> goTo(page + 1)));
        }
        drawControls(row);
        fillRow(row);
    }
}
