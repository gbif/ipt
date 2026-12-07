<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="403.title"/></#assign>
<@errorPage code=403 title=pageTitle menu="manage" area="manage">
    <p><@s.text name="manage.403.body"/></p>
    <p><@s.text name="manage.403.hint"/></p>
</@errorPage>
