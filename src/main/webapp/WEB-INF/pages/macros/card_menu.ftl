<#ftl output_format="HTML">
<#-- The "..." menu of the cards on the metadata pages, see js/card-menu.js -->

<#macro cardMenu>
    <span class="dropdown">
        <button type="button" class="party-icon-btn" data-act="card-menu" data-bs-toggle="dropdown" aria-expanded="false" aria-label="${action.getText('manage.overview.moreActions')}" title="${action.getText('manage.overview.moreActions')}">
            <@icon name="more_horiz"/>
        </button>
        <div class="dropdown-menu dropdown-menu-end" data-card-menu></div>
    </span>
</#macro>

<#-- the texts of the menu and of the question before removing, as data attributes of the element the page's script reads -->
<#macro cardMenuTexts>
data-move-up="${action.getText('eml.party.moveUp')}" data-move-down="${action.getText('eml.party.moveDown')}"
data-copy-from="${action.getText('eml.party.copyFrom')}" data-remove="${action.getText('eml.party.remove')}"
data-remove-title="${action.getText('dialog.party.remove.title', ['{0}'])}" data-remove-text="${action.getText('dialog.party.remove.text')}"
</#macro>
