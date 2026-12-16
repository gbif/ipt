[#ftl output_format="HTML"]
[#setting date_format="yyyy-MM-dd"]
[#setting time_format="HH:mm:ss"]
[#setting datetime_format="iso"]
[#setting locale="${locale}"]
[#setting url_escaping_charset="UTF-8"]
[#-- The language the page is shown in. The Chinese translation is Traditional Chinese --]
[#assign htmlLang = localeLanguage!"en"]
[#if htmlLang == "zh"][#assign htmlLang = "zh-Hant"][/#if]
<!DOCTYPE html>
<html lang="${htmlLang}" class="h-100">
<head>

    <!-- Bootstrap CSS -->
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/bootstrap/bootstrap-5.3.8.min.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/bootstrap/bootstrap-borders.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/dataTables/dataTables-3.1.5.min.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/dataTables/responsive.dataTables-4.1.1.min.css" />

    <!-- IPT CSS -->
    <style>
        :root {
            --color-gbif-primary: ${primaryColor!"61, 125, 37"};
            --color-gbif-danger: ${"211, 47, 47"};
            /* done, OK, public: fixed GBIF green (#3d7d25), not set in Appearance, so a tick never takes a custom primary colour */
            --color-gbif-success: ${"61, 125, 37"};
            --color-gbif-secondary: ${"78, 86, 95"};
            --color-gbif-warning: ${"255, 193, 8"};
            /* the navigation bar is always white, with light grey test-mode stripes; its menu text and current page marker are set in Appearance */
            --navbar-color: ${"255, 255, 255"};
            --navbar-stripe-color: ${"240, 240, 240"};
            --navbar-link-color: ${navbarLinkColor!"78, 86, 95"};
            --navbar-active-tab-color: ${navbarActiveTabColor!"76, 156, 46"};
            --link-color: ${linkColor!"61, 125, 37"};
        }
    </style>
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/fonts/bitter/bitter.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/fonts/rubik/rubik.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/main.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/dialogs.css" />

    <!-- Custom CSS for customizations -->
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/custom.css" />

[#--    <link rel="shortcut icon" href="${baseURL}/appLogo.do" type="image/x-icon" />--]
    <link rel="shortcut icon" href="${baseURL}/images/icons/favicon-16x16.png" type="image/x-icon" />
    <link href="${baseURL}/rss.do" title="Latest Resources" rel="alternate" type="application/rss+xml" />

    <script src="${baseURL}/js/jquery/jquery-3.7.1.min.js"></script>
    [#-- CSRF token of the logged-in user, sent by csrf.js with forms and AJAX requests --]
    [#if iptCsrfToken??]
    <meta name="ipt-csrf-token" content="${iptCsrfToken}" />
    [/#if]
    <script src="${baseURL}/js/csrf.js"></script>
    <script src="${baseURL}/js/dialog.js"></script>
    <script src="${baseURL}/js/global.js"></script>
    <script src="${baseURL}/js/show-password.js"></script>

    <script>
        window.addEventListener("scroll", () => {
            const header = document.querySelector("header");
            const scrollY = window.scrollY;

            if (scrollY > 100) { // Adjust the scroll position where the header should shrink
                header.classList.add("shrink");
            } else {
                header.classList.remove("shrink");
            }
        });
    </script>


    [#-- GOOGLE ANALYTICS - asynchroneous: https://support.google.com/analytics/answer/10271001?hl=en#zippy=%2Cin-this-article --]
    [#if (cfg.analyticsKey!"")?length>1]
        <script async src="https://www.googletagmanager.com/gtag/js?id=${cfg.analyticsKey}"></script>
        <script>
            window.dataLayer = window.dataLayer || [];
            function gtag(){dataLayer.push(arguments);}
            gtag('js', new Date());
            gtag('config', '${cfg.analyticsKey}');
        </script>
    [/#if]

    [#-- Metadata used by browsers (title in browser toolbar, bookmark when added to favorites), search engines (keywords) --]
    [#assign metaKeywords = "GBIF, Global Biodiversity Information Facility, IPT, Integrated Publishing Toolkit, checklist, occurrence, metadata, DwC-A, Darwin Core, Darwin Core Archive, biodiversity data, data paper, EML" /]
    [#-- left unset (not "") when this IPT isn't registered, so pages can test registeredIpt?? --]
    [#if action.getRegisteredIpt()??][#assign registeredIpt = action.getRegisteredIpt()/][/#if]
    [#if resource?? && eml??]
        <meta name="description" content="${eml.description!}" />
        [#if eml.subject?has_content]
            <meta name="keywords" content="${eml.subject?replace(";", ",")}" />
        [/#if]
        <meta name="foaf:topic" content="${cfg.getResourceUri(resource.shortname)}/#dataset"/>
        <meta name="foaf:isPrimaryTopicOf" content="${cfg.getResourceUri(resource.shortname)}">
    [#elseif registeredIpt?has_content]
        <meta name="description" content="${registeredIpt.description!}" />
        <meta name="keywords" content="${metaKeywords}" />
    [#else]
        <meta name="description" content="The Integrated Publishing Toolkit (IPT) is a tool developed by the Global Biodiversity Information Facility (GBIF) to provide an easy and efficient way of publishing biodiversity data." />
        <meta name="keywords" content="${metaKeywords}" />
    [/#if]
    <meta name="generator" content="IPT ${cfg.version!}" />
    <meta name="inventory" content="${baseURL}/inventory/dataset"/>
    <meta name="foaf:seeAlso" content="${baseURL}/dcat"/>
    <meta http-equiv="X-UA-Compatible" content="IE=Edge" />
    <meta name="viewport" content="width=device-width, initial-scale=1">

    [#assign currentMenu = "home"]
    [#assign selectNoResultsFound][@s.text name="select.noResults"/][/#assign]
