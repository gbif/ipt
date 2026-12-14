<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><#if notFoundTitle?has_content>${notFoundTitle}<#else><@s.text name="manage.404.title"/></#if></#assign>
<@errorPage code=404 title=pageTitle menu="manage" area="manage">
    <p><#if notFoundBody?has_content>${notFoundBody}<#else><@s.text name="manage.404.body"/></#if></p>
</@errorPage>
