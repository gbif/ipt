# Front-end libraries

The JavaScript and CSS libraries used by the IPT UI are committed to `src/main/webapp/js` and `src/main/webapp/styles`.
Their versions are tracked in the root `package.json`. npm is not part of the Maven build: building the IPT doesn't need Node.

## Upgrading a library

```sh
npm ci                        # install the versions in package-lock.json
npm install <package>@<version> --save-exact
npm run vendor                # copy the files into src/main/webapp
```

`npm run vendor` copies the files listed in `vendor.mjs` and rebuilds the ProseMirror bundle (`js/prosemirror/prosemirror-bundle.min.js`, exposed as `window.PM`, used by `js/docbook/docbook-editor.js`).
For file names that contain the version, such as `jquery-3.7.1.min.js`, it removes the old file and updates the references in the FTL pages.
It also builds the icon sprite `images/icons/material-icons.svg` from the Material Icons listed in `ICONS` and `ICONS_OUTLINED` in `vendor.mjs`.
Commit `package.json`, `package-lock.json` and the changed files together.

## Icons

Pages show Material Icons (filled, a few outlined) with the `icon` macro from `WEB-INF/pages/macros/icon.ftl`:

```ftl
<#include "/WEB-INF/pages/macros/icon.ftl"/>
<@icon "edit"/>
<@icon name="warning" class="alert-orange-2"/>
```

The icon is 1em square and takes the text colour. To use a new icon, add its name to `ICONS` in `vendor.mjs` and run `npm run vendor`.
For the outlined style add it to `ICONS_OUTLINED` instead and use it with an `_outlined` suffix, e.g. `<@icon "dns_outlined"/>`.
Names are those of the [Material Icons](https://fonts.google.com/icons?icon.set=Material+Icons) set.

Renovate opens upgrade PRs for `package.json`, but doesn't merge them automatically.
Check out the PR branch, run `npm ci && npm run vendor`, test the affected pages, and push the result.

The `UI libraries` GitHub workflow runs `npm audit` and `npm run vendor -- --check`. The check fails if the committed files don't match `package.json`.

## Fonts

The web fonts Bitter and Rubik come from the Fontsource packages `@fontsource-variable/bitter` and `@fontsource-variable/rubik` (SIL Open Font License 1.1), listed in `FONTS` in `vendor.mjs`.
`npm run vendor` copies each into `styles/fonts/<name>/`: `<name>.css` with the `@font-face` rules for the upright and italic styles, the woff2 files they load and the licence as `OFL.txt`.
`inc/header.ftl` and `inc/header_setup.ftl` link both stylesheets. `main.css` uses them through `--ipt-font-serif` (Bitter, for `h1` and `h2`) and `--ipt-font-sans` (Rubik, for everything else).
A browser downloads a font file only for the scripts and styles the page shows text in, e.g. not the Cyrillic file on an English page, and an italic file only when the page has italic text.

## Maintained by hand

These aren't on npm in the form used, or have IPT changes:

- `images/leaflet/`: IPT marker images
- `js/jconfirmation.jquery.js`: jQuery plugin, extended for the IPT
- `styles/fonts/gbificons.*`: GBIF icon font
- `styles/bootstrap/bootstrap-borders.css`: IPT additions to Bootstrap

A file with a version in its name, such as `leaflet-1.9.4.js`, is cached by browsers for a year. Rename it when you change it, and update the FTL pages.
