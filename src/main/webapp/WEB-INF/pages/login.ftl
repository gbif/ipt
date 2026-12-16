<#ftl output_format="HTML">
<#include "/WEB-INF/pages/inc/header.ftl">
<#-- a registered IPT says which one it is, for people who use more than one -->
<#assign iptName = (registeredIpt.name)!""/>
<title><@s.text name="login.title"/><#if iptName?has_content> - ${iptName}</#if></title>
<#assign currentMenu = "account"/>
<#include "/WEB-INF/pages/inc/menu.ftl">

<#-- the line naming the administrator, or saying there is none, under "Forgot your password?" and at the bottom -->
<#macro adminContact>
    <#if adminEmail?has_content>
        <@s.text name="login.admin.address"><@s.param><a class="login-admin-address" href="mailto:${adminEmail}">${adminEmail}</a></@s.param></@s.text>
    <#else>
        <@s.text name="login.admin.none"/>
    </#if>
</#macro>

<main class="container login-container">
    <div class="login-card my-3 border rounded shadow-sm">
        <#-- the page needs a heading for screen readers; on screen the brand and the Log in button say enough -->
        <h1 class="visually-hidden"><@s.text name="login.title"/></h1>
        <div class="login-site-name text-uppercase">Integrated Publishing Toolkit</div>
        <#-- this IPT's name in place of the tagline: the person logging in knows what an IPT is, not always which one this is -->
        <p class="login-sub"><#if iptName?has_content>${iptName}<#else><@s.text name="admin.config.setup.common.tagline"/></#if></p>

        <p class="login-intro"><@s.text name="login.intro.email"/></p>

        <#if continueToKey??>
            <p class="login-continue"><@s.text name="login.continueTo"><@s.param><@s.text name=continueToKey/></@s.param></@s.text></p>
        </#if>

        <div id="action-alerts">
            <#include "/WEB-INF/pages/inc/action_alerts_messages.ftl">
            <#include "/WEB-INF/pages/inc/action_alerts_errors.ftl">
        </div>

        <div id="login-forgot-info" class="alert alert-info text-smaller" hidden>
            <strong class="d-block alert-heading"><@s.text name="login.forgot"/></strong>
            <@s.text name="login.forgot.text"/> <@adminContact/>
        </div>

        <form id="login-form" action="${baseURL}/login.do" method="post" novalidate>
            <input type="hidden" name="csrfToken" value="${loginToken}">

            <div class="mb-3">
                <label for="email" class="form-label"><@s.text name="user.email"/></label>
                <#-- type="text", not "email": authenticate() also accepts "admin" when there is a single admin -->
                <input class="form-control" type="text" inputmode="email" id="email" name="email" value="${email!}"
                       autocomplete="username" autocapitalize="off" spellcheck="false" aria-describedby="email-feedback"
                       <#if !email?has_content>autofocus</#if>>
                <div id="email-feedback" class="invalid-feedback"><@s.text name="login.email.required"/></div>
            </div>

            <div class="mb-3">
                <div class="d-flex justify-content-between align-items-baseline gap-2">
                    <label for="password" class="form-label"><@s.text name="user.password"/></label>
                    <a href="#login-forgot-info" id="login-forgot" class="text-smaller" aria-controls="login-forgot-info" aria-expanded="false"><@s.text name="login.forgot"/></a>
                </div>
                <#-- the password is never written back into the page -->
                <div class="input-group has-validation">
                    <input class="form-control" type="password" id="password" name="password"
                           autocomplete="current-password" aria-describedby="password-feedback password-caps"
                           <#if email?has_content>autofocus</#if>>
                    <button type="button" id="login-show-password" class="btn btn-outline-secondary" data-show-password aria-controls="password" aria-pressed="false"
                            data-show-text="<@s.text name="login.password.show"/>" data-hide-text="<@s.text name="login.password.hide"/>"><@s.text name="login.password.show"/></button>
                    <div id="password-feedback" class="invalid-feedback"><@s.text name="login.password.required"/></div>
                </div>
                <div id="password-caps" class="form-text login-caps" hidden><@s.text name="login.capsLock"/></div>
            </div>

            <button type="submit" class="btn btn-gbif-primary w-100" name="login"><@s.text name="login.submit"/></button>
        </form>

        <p class="login-foot">
            <@s.text name="login.noAccount"/> <@adminContact/>
        </p>

        <#-- the logo links elsewhere, and the menu has no Home for logged-out visitors -->
        <#if (cfg.getLogoRedirectUrl())?has_content>
            <p class="login-foot"><a href="${baseURL}/"><@s.text name="login.iptHome"/></a></p>
        </#if>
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
