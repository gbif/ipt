<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/icon.ftl"/>

<#macro popoverPropertyInfo propertyName>
    <a tabindex="0" role="button"
       class="popover-link"
       data-bs-toggle="popover"
       data-bs-trigger="focus"
       data-bs-html="true"
       data-bs-content="<@s.text name="${propertyName}" escapeHtml=true/>">
        <@icon name="info_outlined" class="text-gbif-primary"/>
    </a>
</#macro>

<#macro popoverTextInfo text>
    <a tabindex="0" role="button"
       class="popover-link"
       data-bs-toggle="popover"
       data-bs-trigger="focus"
       data-bs-html="true"
       data-bs-content="${text?markup_string}">
        <@icon name="info_outlined" class="text-gbif-primary"/>
    </a>
</#macro>
