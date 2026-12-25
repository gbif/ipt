<#ftl output_format="HTML">
<#-- "Copy from another resource" dialog of the contacts and project pages, run by js/people.js -->
<#include "/WEB-INF/pages/macros/dialog.ftl"/>
<#assign dlgTitle><@s.text name="eml.party.picker.title"/></#assign>
<@dialog id="party-picker" title=dlgTitle>
    <div class="modal-body">
        <input type="search" class="form-control" id="party-picker-search" placeholder="${action.getText('eml.party.picker.search')}" aria-label="${action.getText('eml.party.picker.search')}"/>
        <div class="party-picker-results" id="party-picker-results" role="listbox" aria-labelledby="party-picker-title"></div>
    </div>
    <div class="modal-footer">
        <@dialogCancel/>
        <button type="button" class="btn btn-sm btn-gbif-solid" id="party-picker-ok" disabled><@s.text name="button.copy"/></button>
    </div>
</@dialog>
