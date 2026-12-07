<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="manage.404.title"/></#assign>
<@errorPage code=404 title=pageTitle>
    <#if version?has_content && (version > 0)>
        <p><@s.text name="404.portal.resourceWithVersion"><@s.param>${version}</@s.param></@s.text></p>
    <#else>
        <p><@s.text name="manage.404.body"/></p>
    </#if>
</@errorPage>
