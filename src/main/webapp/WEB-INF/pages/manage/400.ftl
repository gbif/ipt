<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="manage.400.title"/></#assign>
<@errorPage code=400 title=pageTitle menu="manage" area="manage">
    <#if badRequestBody?has_content>
        <p>${badRequestBody}</p>
        <#if badRequestHint?has_content><p>${badRequestHint}</p></#if>
    <#else>
        <p><@s.text name="manage.400.body"/></p>
        <p><@s.text name="manage.400.hint"/></p>
    </#if>
</@errorPage>
