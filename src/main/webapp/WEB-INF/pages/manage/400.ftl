<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="manage.400.title"/></#assign>
<#assign pageHint><#if badRequestBody?has_content>${badRequestHint!}<#else><@s.text name="manage.400.hint"/></#if></#assign>
<@errorPage code=400 title=pageTitle menu="manage" area="manage" hint=pageHint>
    <p><#if badRequestBody?has_content>${badRequestBody}<#else><@s.text name="manage.400.body"/></#if></p>
</@errorPage>
