<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#-- a version of an existing resource that was never published (or whose files are gone), or an unknown resource -->
<#assign versionMissing = resource?? && version?? && (version > 0)/>
<#assign pageTitle><#if versionMissing><@s.text name="manage.404.version.title"/><#else><@s.text name="manage.404.title"/></#if></#assign>
<#assign pageHint><#if versionMissing><@s.text name="404.portal.resourceWithVersion.hint"><@s.param>${baseURL}/resource?r=${resource.shortname}#versions</@s.param></@s.text></#if></#assign>
<@errorPage code=404 title=pageTitle hint=pageHint>
    <#if versionMissing>
        <p><@s.text name="404.portal.resourceWithVersion"><@s.param>${version.toPlainString()}</@s.param><@s.param>${resource.title!resource.shortname}</@s.param></@s.text></p>
    <#else>
        <p><@s.text name="manage.404.body"/></p>
    </#if>
</@errorPage>
