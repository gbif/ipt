<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="410.title"/></#assign>
<@errorPage code=410 title=pageTitle>
    <p><@s.text name="410.body"/></p>
</@errorPage>
