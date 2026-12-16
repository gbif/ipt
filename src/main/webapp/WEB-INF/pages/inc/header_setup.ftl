[#ftl output_format="HTML"]
[#import "/WEB-INF/pages/macros/ipt_logo.ftl" as logo]
[#setting url_escaping_charset="UTF-8"]
[#-- The language the page is shown in. The Chinese translation is Traditional Chinese --]
[#assign htmlLang = localeLanguage!"en"]
[#if htmlLang == "zh"][#assign htmlLang = "zh-Hant"][/#if]
<!DOCTYPE html>
<html lang="${htmlLang}" class="h-100">
<head>
    <meta name="copyright" lang="en" content="GBIF" />
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>[@s.text name="admin.config.setup.title"/]</title>

    <!-- Bootstrap CSS -->
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/bootstrap/bootstrap-5.3.8.min.css">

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

        #navbarNavDropdown {
            padding-top: 0.5rem;
            padding-bottom: 0.5rem;
        }
    </style>
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/fonts/bitter/bitter.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/fonts/rubik/rubik.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/main.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/page-heading.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/overview.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/settings.css" />
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/setup.css" />

    <!-- Custom CSS for customizations -->
    <link rel="stylesheet" type="text/css" href="${baseURL}/styles/custom.css" />

    <link rel="shortcut icon" href="${baseURL}/images/icons/favicon-16x16.png" type="image/x-icon" />

    <script src="${baseURL}/js/jquery/jquery-3.7.1.min.js"></script>
    [#-- CSRF token of the logged-in user, sent by csrf.js with forms and AJAX requests --]
    [#if iptCsrfToken??]
    <meta name="ipt-csrf-token" content="${iptCsrfToken}" />
    [/#if]
    <script src="${baseURL}/js/csrf.js"></script>
    <script src="${baseURL}/js/global.js"></script>

</head>
<body class="bg-body d-flex flex-column h-100">

<header>

    <nav class="navbar navbar-expand-lg navbar-dark fixed-top bg-gbif-main-navbar py-1 border-bottom">
        <div class="container">
            <a href="${baseURL}/" rel="home" title="Logo" class="navbar-brand" >
                [@logo.iptLogo id="gbif-logo-setup"/]
            </a>
            <!-- Languages -->
            <div id="navbarNavDropdown">
                [#include "/WEB-INF/pages/inc/languages.ftl"/]
            </div>
        </div>
    </nav>

</header>
