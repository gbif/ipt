<#ftl output_format="HTML">
<#--
  Lists of small cards on the EML pages (Citations and links, Collection Data); js/eml-cards.js renames the fields and
  numbers the cards. Card fields of a stored item are named base[i].field (base[i] for a plain value); the template's are
  named TPL.field (TPL).

  <@cardList base="eml.collections" titleKey=... addKey=... emptyKey=...; part>
      <#if part == "cards"> stored cards </#if>
      <#if part == "template"> one card with TPL names </#if>
  </@cardList>
-->

<#include "/WEB-INF/pages/macros/card_menu.ftl"/>

<#macro cardList base titleKey addKey emptyKey>
    <div class="ec-list" data-cards="${base}" data-title="${action.getText(titleKey)}"
         data-removed="${action.getText('eml.party.removed')}" data-moved="${action.getText('eml.party.moved')}"
         <@cardMenuTexts/>>
        <div class="ms-steps" data-items><#nested "cards"></div>
        <p class="geo-hint mt-0" data-empty hidden><@s.text name=emptyKey/></p>
        <#-- errors for the whole list, e.g. a list that must not be empty -->
        <#local listErrors = (action.fieldErrors[base])![]/>
        <#if listErrors?has_content>
            <ul class="list-unstyled text-gbif-danger small mb-0 mt-1"><#list listErrors as message><li>${message}</li></#list></ul>
        </#if>
        <div class="add-buttons">
            <button type="button" class="btn btn-sm btn-outline-gbif-primary" data-act="add"><@icon "add"/><span><@s.text name=addKey/></span></button>
        </div>
        <template data-template><#nested "template"></template>
    </div>
</#macro>

<#--
  The header of a card: grip, number ("Collection 1"; none for a one-field card, whose field goes in the header
  instead, as the nested content) and menu.
-->
<#macro cardHead titleKey index=-1 inline=false>
    <div class="ms-step-head">
        <span class="party-grip" title="${action.getText('eml.party.dragToReorder')}" aria-hidden="true">
            <@icon "drag_indicator"/>
        </span>
        <#if inline>
            <div class="ec-inline-field"><#nested></div>
        <#else>
            <span class="ms-step-title" data-card-title><#if (index >= 0)>${action.getText(titleKey)?replace('{0}', (index + 1)?c)}</#if></span>
        </#if>
        <@cardMenu/>
    </div>
</#macro>
