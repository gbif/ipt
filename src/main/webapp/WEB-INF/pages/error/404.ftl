<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="404.title"/></#assign>
<@errorPage code=404 title=pageTitle>
    <p><@s.text name="404.body"/></p>
</@errorPage>
