<#ftl output_format="HTML">
<#if help?has_content>
    <a tabindex="0" role="button"
       class="popover-link"
       data-bs-toggle="popover"
       data-bs-trigger="focus"
       data-bs-html="true"
       data-bs-content="<#include '/WEB-INF/pages/macros/help_icon_popover.ftl'>">
        <@icon name="info_outlined" class="text-gbif-primary help-icon-m"/>
    </a>
</#if>
