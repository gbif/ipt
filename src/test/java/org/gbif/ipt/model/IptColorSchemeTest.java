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

import java.util.Properties;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class IptColorSchemeTest {

  @Test
  public void testNormalizeHex() {
    assertEquals("#3d7d25", IptColorScheme.normalizeHex("#3D7D25"));
    assertEquals("#3d7d25", IptColorScheme.normalizeHex(" 3d7d25 "));
    assertEquals("#aabbcc", IptColorScheme.normalizeHex("#abc"));
    assertNull(IptColorScheme.normalizeHex(null));
    assertNull(IptColorScheme.normalizeHex(""));
    assertNull(IptColorScheme.normalizeHex("#fff0"));
    assertNull(IptColorScheme.normalizeHex("green"));
    assertNull(IptColorScheme.normalizeHex("#12345g"));
  }

  @Test
  public void testToRgbFallsBackToDefault() {
    assertEquals("61, 125, 37", IptColorScheme.toRgb("#3d7d25", "#ffffff"));
    assertEquals("255, 255, 255", IptColorScheme.toRgb("not a colour", "#ffffff"));
    assertEquals("255, 255, 255", IptColorScheme.toRgb(null, "#fff"));
  }

  @Test
  public void testMalformedPropertiesGetDefaults() {
    Properties props = new Properties();
    props.setProperty(IptColorScheme.PRIMARY_COLOR_PROPERTY, "#ABC");
    props.setProperty(IptColorScheme.NAVBAR_LINK_COLOR_PROPERTY, "rgb(1,2,3)");
    IptColorScheme scheme = new IptColorScheme(props);
    assertEquals("#aabbcc", scheme.getPrimaryColor());
    assertEquals(IptColorScheme.NAVBAR_LINK_COLOR_DEFAULT_VALUE, scheme.getNavbarLinkColor());
    assertEquals(IptColorScheme.LINK_COLOR_DEFAULT_VALUE, scheme.getLinkColor());
  }

  @Test
  public void testLegacyDefault() {
    assertTrue(IptColorScheme.legacyDefaults().isLegacyDefault());

    // the short-lived green link default counts as default too
    IptColorScheme greenLink = IptColorScheme.legacyDefaults();
    greenLink.setLinkColor("#61a861");
    assertTrue(greenLink.isLegacyDefault());

    IptColorScheme custom = IptColorScheme.legacyDefaults();
    custom.setPrimaryColor("#003361");
    assertFalse(custom.isLegacyDefault());

    // missing values in an old file are the old defaults, not the new ones
    IptColorScheme fromEmptyFile = IptColorScheme.fromLegacy(new Properties());
    assertTrue(fromEmptyFile.isLegacyDefault());

    // the old default white menu text and marker (on a green bar) count as default too
    Properties oldDefaults = new Properties();
    oldDefaults.setProperty(IptColorScheme.NAVBAR_COLOR_PROPERTY, "#78b578");
    oldDefaults.setProperty(IptColorScheme.NAVBAR_LINK_COLOR_PROPERTY, "#ffffff");
    oldDefaults.setProperty(IptColorScheme.NAVBAR_ACTIVE_TAB_COLOR_PROPERTY, "#ffffff");
    assertTrue(IptColorScheme.fromLegacy(oldDefaults).isLegacyDefault());
  }

  @Test
  public void testColoursForAnotherBarFallBackOnWhite() {
    // saved for a blue bar: white menu text and marker can't be read on the white bar, the primary colour can stay
    Properties blueBar = new Properties();
    blueBar.setProperty(IptColorScheme.NAVBAR_COLOR_PROPERTY, "#0078b4");
    blueBar.setProperty(IptColorScheme.NAVBAR_LINK_COLOR_PROPERTY, "#ffffff");
    blueBar.setProperty(IptColorScheme.NAVBAR_ACTIVE_TAB_COLOR_PROPERTY, "#ffffff");
    blueBar.setProperty(IptColorScheme.PRIMARY_COLOR_PROPERTY, "#0078b4");
    IptColorScheme scheme = new IptColorScheme(blueBar);
    assertEquals(IptColorScheme.NAVBAR_LINK_COLOR_DEFAULT_VALUE, scheme.getNavbarLinkColor());
    assertEquals(IptColorScheme.NAVBAR_ACTIVE_TAB_COLOR_DEFAULT_VALUE, scheme.getNavbarActiveTabColor());
    assertEquals("#0078b4", scheme.getPrimaryColor());

    // readable colours saved for another bar stay
    blueBar.setProperty(IptColorScheme.NAVBAR_LINK_COLOR_PROPERTY, "#231f20");
    blueBar.setProperty(IptColorScheme.NAVBAR_ACTIVE_TAB_COLOR_PROPERTY, "#0078b4");
    scheme = new IptColorScheme(blueBar);
    assertEquals("#231f20", scheme.getNavbarLinkColor());
    assertEquals("#0078b4", scheme.getNavbarActiveTabColor());

    // saved for the white bar (or without a bar colour): kept as saved, even when hard to read
    Properties whiteBar = new Properties();
    whiteBar.setProperty(IptColorScheme.NAVBAR_LINK_COLOR_PROPERTY, "#eeeeee");
    assertEquals("#eeeeee", new IptColorScheme(whiteBar).getNavbarLinkColor());
  }

  @Test
  public void testCopy() {
    IptColorScheme scheme = IptColorScheme.presets().get("whiteBlue");
    IptColorScheme copy = new IptColorScheme(scheme);
    assertNotSame(scheme, copy);
    assertEquals(scheme, copy);
    copy.setPrimaryColor("#000000");
    assertEquals(IptColorScheme.GBIF_BLUE, scheme.getPrimaryColor());
  }

  @Test
  public void testDefaultIsFirstPreset() {
    assertEquals(new IptColorScheme(), IptColorScheme.presets().values().iterator().next());
  }

  @Test
  public void testPresetsPassContrast() {
    for (IptColorScheme s : IptColorScheme.presets().values()) {
      // the white bar and its test-mode stripes (inc/header.ftl)
      String stripe = "#f0f0f0";
      assertTrue(contrast(s.getNavbarLinkColor(), IptColorScheme.NAVBAR_COLOR) >= 4.5, s.toString());
      assertTrue(contrast(s.getNavbarLinkColor(), stripe) >= 4.5, s.toString());
      assertTrue(contrast(s.getNavbarActiveTabColor(), IptColorScheme.NAVBAR_COLOR) >= 3, s.toString());
      assertTrue(contrast(s.getNavbarActiveTabColor(), stripe) >= 3, s.toString());
      assertTrue(contrast(s.getPrimaryColor(), "#ffffff") >= 4.5, s.toString());
      assertTrue(contrast(s.getLinkColor(), "#ffffff") >= 4.5, s.toString());
    }
  }

  private static double contrast(String a, String b) {
    double la = luminance(a);
    double lb = luminance(b);
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
  }

  private static double luminance(String hex) {
    double[] l = new double[3];
    for (int i = 0; i < 3; i++) {
      double v = Integer.parseInt(hex.substring(1 + 2 * i, 3 + 2 * i), 16) / 255.0;
      l[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }
    return 0.2126 * l[0] + 0.7152 * l[1] + 0.0722 * l[2];
  }
}
