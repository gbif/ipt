[#ftl output_format="HTML"]
[#-- Shown by inc/menu.ftl when the styles can't be loaded from the IPT public URL. Nothing here may come from that URL,
     so the page has no header include and carries its own styles, laid out like the shared error pages
     (macros/error_page.ftl): one open column, "Error" above the title, the explanation below. --]
[#setting locale="${locale}"]
<!DOCTYPE html>
<html lang="${locale}">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>[@s.text name="error.fallback.title"/]</title>
    <style>
        *, *::before, *::after { box-sizing: border-box; }
        body {
            margin: 0;
            /* System fonts: the IPT's own fonts are served from the public URL too */
            font-family: system-ui, -apple-system, "Segoe UI", "Helvetica Neue", Arial, sans-serif;
            font-size: 1rem;
            line-height: 1.5;
            color: #4f4c4d;
            background-color: #fff;
        }
        /* Bootstrap container widths */
        .fb-wrap {
            margin: 0 auto;
            padding: 0 12px;
        }
        @media (min-width: 576px) { .fb-wrap { max-width: 540px; } }
        @media (min-width: 768px) { .fb-wrap { max-width: 720px; } }
        @media (min-width: 992px) { .fb-wrap { max-width: 960px; } }
        @media (min-width: 1200px) { .fb-wrap { max-width: 1140px; } }
        @media (min-width: 1400px) { .fb-wrap { max-width: 1320px; } }
        main.fb-wrap {
            padding-top: 48px;
            padding-bottom: 48px;
        }
        .fb-col {
            max-width: 40rem;
        }
        .fb-code {
            font-size: 0.75rem;
            font-weight: 500;
            letter-spacing: 0.06em;
            text-transform: uppercase;
            color: #6c757d;
            margin-bottom: 12px;
        }
        h1 {
            margin: 0 0 16px;
            font-family: Georgia, "Times New Roman", serif;
            font-size: 2rem;
            font-weight: 500;
            line-height: 1.1875;
            color: #4f4c4d;
        }
        main p {
            margin: 0 0 16px;
        }
        a {
            color: #40852a;
            text-decoration: underline;
        }
        a:hover {
            color: #31641e;
        }
    </style>
</head>
<body>
<main class="fb-wrap">
    <div class="fb-col">
        <div class="fb-code">[@s.text name="basic.error"/]</div>
        <h1>[@s.text name="error.fallback.title"/]</h1>
        <p>
            [@s.text name="error.fallback.description"][@s.param]${baseURL}[/@s.param][@s.param]https://ipt.gbif.org/manual/en/ipt/latest/[/@s.param][/@s.text]
        </p>
    </div>
</main>
</body>
</html>
