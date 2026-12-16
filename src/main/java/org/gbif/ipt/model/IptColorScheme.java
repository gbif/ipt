/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gbif.ipt.model;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The colours of the IPT's pages that an administrator sets, as #rrggbb. The navigation bar is always white and the IPT
 * logo keeps its own colours; set here are the menu text and the current page marker on that bar, and the primary and
 * link colours of the pages. The defaults are the "White and green" scheme: grey menu text, the GBIF green (#4c9c2e)
 * for the current page marker, and gbif.org's darker green (#3d7d25) for buttons and links, dark enough for text on
 * white (WCAG 4.5 : 1). The other colours are from the GBIF colour palette (2025).
 */
public class IptColorScheme {

  public static final String PRIMARY_COLOR_PROPERTY = "primaryColor";
  /** The navigation bar colour of IPT 3.x and of 3.4 before it became white; only read, see {@link #IptColorScheme(Properties)}. */
  public static final String NAVBAR_COLOR_PROPERTY = "navbarColor";
  public static final String NAVBAR_LINK_COLOR_PROPERTY = "navbarLinkColor";
  public static final String NAVBAR_ACTIVE_TAB_COLOR_PROPERTY = "navbarActiveTabColor";
  public static final String LINK_COLOR_PROPERTY = "linkColor";

  /** GBIF green from the GBIF colour palette; below 4.5 : 1 on white, so used for lines only. */
  public static final String GBIF_GREEN = "#4c9c2e";
  /** The darker GBIF green of gbif.org (--primary700, its link hover colour); 5 : 1 with white: buttons and links. */
  public static final String GBIF_GREEN_DARK = "#3d7d25";
  /** The IPT's header grey. */
  public static final String GBIF_GREY = "#4e565f";
  /** Matisse, from the GBIF colour palette. */
  public static final String GBIF_BLUE = "#0078b4";
  /** Solid black, from the GBIF colour palette. */
  public static final String GBIF_BLACK = "#231f20";
  public static final String WHITE = "#ffffff";
  /** The navigation bar: always white. */
  public static final String NAVBAR_COLOR = WHITE;
  /** The navigation bar of IPT 3.0 to 3.4 by default. */
  private static final String LEGACY_NAVBAR_COLOR = "#78b578";

  public static final String PRIMARY_COLOR_DEFAULT_VALUE = GBIF_GREEN_DARK;
  public static final String NAVBAR_LINK_COLOR_DEFAULT_VALUE = GBIF_GREY;
  public static final String NAVBAR_ACTIVE_TAB_COLOR_DEFAULT_VALUE = GBIF_GREEN;
  public static final String LINK_COLOR_DEFAULT_VALUE = GBIF_GREEN_DARK;

  /** WCAG minimums on the white bar: text, and lines such as the current page marker. */
  private static final double MIN_CONTRAST_TEXT = 4.5;
  private static final double MIN_CONTRAST_LINE = 3;

  private static final Pattern HEX = Pattern.compile("#?([0-9a-fA-F]{6}|[0-9a-fA-F]{3})");

  private String primaryColor = PRIMARY_COLOR_DEFAULT_VALUE;
  private String navbarLinkColor = NAVBAR_LINK_COLOR_DEFAULT_VALUE;
  private String navbarActiveTabColor = NAVBAR_ACTIVE_TAB_COLOR_DEFAULT_VALUE;
  private String linkColor = LINK_COLOR_DEFAULT_VALUE;

  /**
   * The default scheme ("White and green").
   */
  public IptColorScheme() {
  }

  public IptColorScheme(String primaryColor, String navbarLinkColor, String navbarActiveTabColor, String linkColor) {
    this.primaryColor = primaryColor;
    this.navbarLinkColor = navbarLinkColor;
    this.navbarActiveTabColor = navbarActiveTabColor;
    this.linkColor = linkColor;
  }

  /**
   * Copy constructor.
   */
  public IptColorScheme(IptColorScheme other) {
    this(other.primaryColor, other.navbarLinkColor, other.navbarActiveTabColor, other.linkColor);
  }

  /**
   * Reads a scheme from properties (ipt-color-scheme-v2.properties). A missing or malformed value gets the default, so
   * a hand-edited file can't break the pages. Colours saved for another bar colour than white, before the bar became
   * white, that can't be read on white (such as white menu text) get the defaults too.
   */
  public IptColorScheme(Properties props) {
    this(props, new IptColorScheme(), WHITE);
  }

  /**
   * Reads the colours of IPT 3.0 to 3.4 (ipt-color-scheme.properties). Missing or malformed values are those versions'
   * defaults; menu text and current page marker that can't be read on the white bar get today's defaults.
   */
  public static IptColorScheme fromLegacy(Properties props) {
    return new IptColorScheme(props, legacyDefaults(), LEGACY_NAVBAR_COLOR);
  }

  private IptColorScheme(Properties props, IptColorScheme defaults, String defaultNavbarColor) {
    primaryColor = valueOrDefault(props.getProperty(PRIMARY_COLOR_PROPERTY), defaults.primaryColor);
    navbarLinkColor = valueOrDefault(props.getProperty(NAVBAR_LINK_COLOR_PROPERTY), defaults.navbarLinkColor);
    navbarActiveTabColor = valueOrDefault(props.getProperty(NAVBAR_ACTIVE_TAB_COLOR_PROPERTY), defaults.navbarActiveTabColor);
    linkColor = valueOrDefault(props.getProperty(LINK_COLOR_PROPERTY), defaults.linkColor);
    String savedNavbarColor = valueOrDefault(props.getProperty(NAVBAR_COLOR_PROPERTY), defaultNavbarColor);
    if (!NAVBAR_COLOR.equals(savedNavbarColor)) {
      if (contrastWithWhite(navbarLinkColor) < MIN_CONTRAST_TEXT) {
        navbarLinkColor = NAVBAR_LINK_COLOR_DEFAULT_VALUE;
      }
      if (contrastWithWhite(navbarActiveTabColor) < MIN_CONTRAST_LINE) {
        navbarActiveTabColor = NAVBAR_ACTIVE_TAB_COLOR_DEFAULT_VALUE;
      }
    }
  }

  /**
   * The schemes offered on the Appearance page, by key (admin.uiManagement.scheme.KEY); the first is the default.
   * A green, blue or black accent on the white bar. All of them reach 4.5 : 1 for text and 3 : 1 for the current page
   * marker, also on the test-mode stripes.
   */
  public static Map<String, IptColorScheme> presets() {
    Map<String, IptColorScheme> presets = new LinkedHashMap<>();
    presets.put("whiteGreen", new IptColorScheme());
    presets.put("whiteBlue", new IptColorScheme(GBIF_BLUE, GBIF_GREY, GBIF_BLUE, GBIF_BLUE));
    presets.put("whiteBlack", new IptColorScheme(GBIF_BLACK, GBIF_GREY, GBIF_BLACK, GBIF_GREEN_DARK));
    return presets;
  }

  /**
   * The colours IPT 3.0 to 3.4 used by default, as they are read for the white bar: their white menu text and current
   * page marker (on a green bar) become today's defaults. Their file, ipt-color-scheme.properties, is read only to
   * offer an administrator's own colours again.
   */
  public static IptColorScheme legacyDefaults() {
    return new IptColorScheme("#61a861", NAVBAR_LINK_COLOR_DEFAULT_VALUE, NAVBAR_ACTIVE_TAB_COLOR_DEFAULT_VALUE, "#4ba2ce");
  }

  /**
   * @return true when this scheme equals the IPT 3.x defaults; the link colour may also be the primary green, the
   * link default for a short time before the new defaults
   */
  public boolean isLegacyDefault() {
    IptColorScheme legacy = legacyDefaults();
    if (Objects.equals(linkColor, legacy.primaryColor)) {
      legacy.linkColor = legacy.primaryColor;
    }
    return equals(legacy);
  }

  /**
   * @return the value as lower case #rrggbb (#abc is expanded), or null if it isn't a hex colour
   */
  public static String normalizeHex(String value) {
    if (value == null) {
      return null;
    }
    Matcher m = HEX.matcher(value.trim());
    if (!m.matches()) {
      return null;
    }
    String hex = m.group(1).toLowerCase(Locale.ROOT);
    if (hex.length() == 3) {
      hex = "" + hex.charAt(0) + hex.charAt(0) + hex.charAt(1) + hex.charAt(1) + hex.charAt(2) + hex.charAt(2);
    }
    return "#" + hex;
  }

  /**
   * @return "r, g, b" for a CSS variable used as rgb(var(--x)) or rgba(var(--x), a); the default if the value isn't a
   * hex colour
   */
  public static String toRgb(String hex, String defaultHex) {
    String h = normalizeHex(hex);
    if (h == null) {
      h = normalizeHex(defaultHex);
    }
    return Integer.parseInt(h.substring(1, 3), 16) + ", "
        + Integer.parseInt(h.substring(3, 5), 16) + ", "
        + Integer.parseInt(h.substring(5, 7), 16);
  }

  /**
   * @return the WCAG contrast ratio of a #rrggbb colour with white
   */
  static double contrastWithWhite(String hex) {
    int[] c = {
        Integer.parseInt(hex.substring(1, 3), 16),
        Integer.parseInt(hex.substring(3, 5), 16),
        Integer.parseInt(hex.substring(5, 7), 16)};
    return 1.05 / (luminance(c) + 0.05);
  }

  private static double luminance(int[] rgb) {
    double[] l = new double[3];
    for (int i = 0; i < 3; i++) {
      double v = rgb[i] / 255.0;
      l[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }
    return 0.2126 * l[0] + 0.7152 * l[1] + 0.0722 * l[2];
  }

  private static String valueOrDefault(String value, String defaultValue) {
    return Objects.requireNonNullElse(normalizeHex(value), defaultValue);
  }

  public Properties toProperties() {
    Properties props = new Properties();
    props.setProperty(PRIMARY_COLOR_PROPERTY, primaryColor);
    props.setProperty(NAVBAR_LINK_COLOR_PROPERTY, navbarLinkColor);
    props.setProperty(NAVBAR_ACTIVE_TAB_COLOR_PROPERTY, navbarActiveTabColor);
    props.setProperty(LINK_COLOR_PROPERTY, linkColor);
    return props;
  }

  public String getPrimaryColor() {
    return primaryColor;
  }

  public void setPrimaryColor(String primaryColor) {
    this.primaryColor = primaryColor;
  }

  public String getNavbarLinkColor() {
    return navbarLinkColor;
  }

  public void setNavbarLinkColor(String navbarLinkColor) {
    this.navbarLinkColor = navbarLinkColor;
  }

  public String getNavbarActiveTabColor() {
    return navbarActiveTabColor;
  }

  public void setNavbarActiveTabColor(String navbarActiveTabColor) {
    this.navbarActiveTabColor = navbarActiveTabColor;
  }

  public String getLinkColor() {
    return linkColor;
  }

  public void setLinkColor(String linkColor) {
    this.linkColor = linkColor;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (o == null || getClass() != o.getClass()) return false;
    IptColorScheme that = (IptColorScheme) o;
    return Objects.equals(primaryColor, that.primaryColor)
        && Objects.equals(navbarLinkColor, that.navbarLinkColor)
        && Objects.equals(navbarActiveTabColor, that.navbarActiveTabColor)
        && Objects.equals(linkColor, that.linkColor);
  }

  @Override
  public int hashCode() {
    return Objects.hash(primaryColor, navbarActiveTabColor, navbarLinkColor, linkColor);
  }

  @Override
  public String toString() {
    return new StringJoiner(", ", IptColorScheme.class.getSimpleName() + "[", "]")
        .add("primaryColor='" + primaryColor + "'")
        .add("navbarLinkColor='" + navbarLinkColor + "'")
        .add("navbarActiveTabColor='" + navbarActiveTabColor + "'")
        .add("linkColor='" + linkColor + "'")
        .toString();
  }
}
