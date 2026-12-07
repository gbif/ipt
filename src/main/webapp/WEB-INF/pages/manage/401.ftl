<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="manage.401.title"/></#assign>
<@errorPage code=401 title=pageTitle menu="manage" area="manage">
    <p><@s.text name="manage.401.body"/></p>
    <p><@s.text name="manage.401.hint"/></p>
</@errorPage>
