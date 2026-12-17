<#ftl output_format="HTML">
<#include "/WEB-INF/pages/inc/header.ftl">
<#-- a registered IPT says which one it is, for people who use more than one -->
<#assign iptName = (registeredIpt.name)!""/>
<title><@s.text name="login.title"/><#if iptName?has_content> - ${iptName}</#if></title>
<#-- "login": the menu leaves out its Log in button, which would lead to this page -->
<#assign currentMenu = "login"/>
<#include "/WEB-INF/pages/inc/menu.ftl">

<#-- the line naming the administrator, or saying there is none, under "Forgot your password?" and in the box below the form -->
<#macro adminContact>
    <#if adminEmail?has_content>
        <@s.text name="login.admin.address"><@s.param><a class="login-admin-address" href="mailto:${adminEmail}">${adminEmail}</a></@s.param></@s.text>
    <#else>
        <@s.text name="login.admin.none"/>
    </#if>
</#macro>

<main class="container login-container">
    <div class="login-page">
        <h1 class="ipt-page-title login-title"><@s.text name="login.title"/></h1>
        <#-- after a redirect from a page that needs a login, the heading's sentence goes on: where logging in leads -->
        <#if continueToKey??>
            <p class="login-sub"><@s.text name="login.continueTo"><@s.param><@s.text name=continueToKey/></@s.param></@s.text></p>
        </#if>

        <#-- "Forgot your password?" opens its note among the alerts, in the same look, so their texts line up -->
        <div id="action-alerts">
            <#include "/WEB-INF/pages/inc/action_alerts_messages.ftl">
            <#include "/WEB-INF/pages/inc/action_alerts_errors.ftl">
            <div id="login-forgot-info" class="alert alert-info login-forgot-info" hidden>
                <div class="me-3"><@icon name="info" class="alert-blue-2"/></div>
                <div class="overflow-x-hidden">
                    <strong class="d-block alert-heading"><@s.text name="login.forgot"/></strong>
                    <@s.text name="login.forgot.text"/> <@adminContact/>
                </div>
            </div>
        </div>

        <form id="login-form" action="${baseURL}/login.do" method="post" novalidate>
            <input type="hidden" name="csrfToken" value="${loginToken}">

            <div class="login-field">
                <label for="email" class="form-label"><@s.text name="user.email"/></label>
                <#-- type="text", not "email": authenticate() also accepts "admin" when there is a single admin -->
                <input class="form-control" type="text" inputmode="email" id="email" name="email" value="${email!}"
                       placeholder="name@example.org"
                       autocomplete="username" autocapitalize="off" spellcheck="false" aria-describedby="email-feedback"
                       <#if !email?has_content>autofocus</#if>>
                <div id="email-feedback" class="invalid-feedback"><@s.text name="login.email.required"/></div>
            </div>

            <div class="login-field">
                <div class="d-flex justify-content-between align-items-baseline gap-2">
                    <label for="password" class="form-label"><@s.text name="user.password"/></label>
                    <a href="#login-forgot-info" id="login-forgot" aria-controls="login-forgot-info" aria-expanded="false"><@s.text name="login.forgot"/></a>
                </div>
                <#-- the password is never written back into the page; Show sits inside the field -->
                <div class="login-password">
                    <input class="form-control" type="password" id="password" name="password"
                           autocomplete="current-password" aria-describedby="password-feedback password-caps"
                           <#if email?has_content>autofocus</#if>>
                    <button type="button" id="login-show-password" class="login-show" data-show-password aria-controls="password" aria-pressed="false"
                            data-show-text="<@s.text name="login.password.show"/>" data-hide-text="<@s.text name="login.password.hide"/>"><@s.text name="login.password.show"/></button>
                    <div id="password-feedback" class="invalid-feedback"><@s.text name="login.password.required"/></div>
                </div>
                <div id="password-caps" class="form-text login-caps" hidden><@s.text name="login.capsLock"/></div>
            </div>

            <button type="submit" class="btn btn-gbif-primary w-100" name="login"><@s.text name="login.submit"/></button>
        </form>

        <p class="login-account">
            <@s.text name="login.noAccount"/> <@adminContact/>
        </p>

        <#-- always there: the logo may link elsewhere, and the menu has no Home for logged-out visitors -->
        <p class="login-home"><a href="${baseURL}/"><span aria-hidden="true">&larr;</span> <@s.text name="login.iptHome"/></a></p>
    </div>
</main>

<script>
    (function () {
        var form = document.getElementById("login-form");
        var email = document.getElementById("email");
        var password = document.getElementById("password");

        // empty fields are flagged under the field, and the first one gets the focus
        form.addEventListener("submit", function (e) {
            var emptyEmail = !email.value.trim(), emptyPassword = !password.value;
            email.classList.toggle("is-invalid", emptyEmail);
            password.classList.toggle("is-invalid", emptyPassword);
            if (emptyEmail || emptyPassword) {
                e.preventDefault();
                (emptyEmail ? email : password).focus();
            }
        });
        [email, password].forEach(function (input) {
            input.addEventListener("input", function () { input.classList.remove("is-invalid"); });
        });

        // "Forgot your password?" shows who can set a new one
        var forgot = document.getElementById("login-forgot");
        var forgotInfo = document.getElementById("login-forgot-info");
        forgot.addEventListener("click", function (e) {
            e.preventDefault();
            forgotInfo.hidden = !forgotInfo.hidden;
            forgot.setAttribute("aria-expanded", String(!forgotInfo.hidden));
        });

        // Caps Lock warning while typing the password
        var caps = document.getElementById("password-caps");
        function checkCaps(e) {
            if (e.getModifierState) {
                caps.hidden = !e.getModifierState("CapsLock");
            }
        }
        password.addEventListener("keydown", checkCaps);
        password.addEventListener("keyup", checkCaps);
        password.addEventListener("blur", function () { caps.hidden = true; });
    })();
</script>

<#include "/WEB-INF/pages/inc/footer.ftl">
