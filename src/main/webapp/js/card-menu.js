/*
 * The "..." menu of the cards on the metadata pages, and the question before a card is removed. Used by contacts.js,
 * project.js, eml-cards.js and the sampling methods page. The button, the empty menu and the texts (moveUp, moveDown,
 * copyFrom, remove, removeTitle, removeText) come from macros/card_menu.ftl. A page fills the menu when it opens
 * (show.bs.dropdown) and handles the clicks on [data-act].
 */
window.IptCardMenu = (function () {
    'use strict';

    function escape(value) {
        const el = document.createElement('div');
        el.textContent = value;
        return el.innerHTML;
    }

    // options: first, last (can't move further), copy (offers "Copy from")
    function fill(menu, text, options) {
        const item = (act, label, disabled, danger) => `<button type="button" class="dropdown-item${danger ? ' dropdown-item-danger' : ''}`
            + `${disabled ? ' disabled' : ''}" data-act="${act}"${disabled ? ' disabled' : ''}>${escape(label)}</button>`;
        // the people to copy from may have been listed here (.party-menu)
        menu.classList.remove('party-menu');
        menu.innerHTML = item('up', text.moveUp, options.first)
            + item('down', text.moveDown, options.last)
            + (options.copy ? item('card-copy', text.copyFrom) : '')
            + '<div class="dropdown-divider"></div>'
            + item('remove', text.remove, false, true);
    }

    // asks "Remove {name}?", or the unnamed question if there is no name; resolves to true for Remove
    function confirmRemove(text, name, unnamed) {
        return window.IPT.confirm({
            title: name ? text.removeTitle.replace('{0}', () => escape(name)) : unnamed,
            text: escape(text.removeText),
            confirm: text.remove
        }).then(result => !!result);
    }

    return {fill: fill, confirmRemove: confirmRemove};
})();
