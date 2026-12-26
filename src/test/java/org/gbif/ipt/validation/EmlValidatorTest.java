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
package org.gbif.ipt.validation;

import org.gbif.api.vocabulary.Language;
import org.gbif.ipt.IptBaseTest;
import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.model.Organisation;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.voc.MetadataSection;
import org.gbif.ipt.i18n.I18n;
import org.gbif.ipt.i18n.StrutsI18n;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.metadata.eml.ipt.EmlFactory;
import org.gbif.metadata.eml.ipt.model.Agent;
import org.gbif.metadata.eml.ipt.model.BBox;
import org.gbif.metadata.eml.ipt.model.Collection;
import org.gbif.metadata.eml.ipt.model.Eml;
import org.gbif.metadata.eml.ipt.model.GeospatialCoverage;
import org.gbif.metadata.eml.ipt.model.MaintenanceUpdateFrequency;
import org.gbif.metadata.eml.ipt.model.Party;
import org.gbif.metadata.eml.ipt.model.Project;
import org.gbif.metadata.eml.ipt.model.ProjectAward;
import org.gbif.metadata.eml.ipt.model.UserId;
import org.gbif.utils.file.FileUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.xml.parsers.ParserConfigurationException;

import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class EmlValidatorTest extends IptBaseTest {
  private EmlValidator validator;
  private Resource resource;
  private Eml eml;
  private Agent badAgent;
  private BaseAction action;
  private Organisation organisation;

  @BeforeEach
  public void before() throws IOException, SAXException, ParserConfigurationException {
    AppConfig mockCfg = mock(AppConfig.class);
    SimpleTextProvider mockTextProvider = mock(SimpleTextProvider.class);
    RegistrationManager mockRegistrationManager = mock(RegistrationManager.class);
    // instance of EmlValidator using mock AppConfig, RegistrationManager, and SimpleTextProvider
    validator = new EmlValidator(mockCfg, mockRegistrationManager, mockTextProvider);
    // instance of BaseAction
    action = new BaseAction(mockTextProvider, mockCfg, mockRegistrationManager);

    // load sample eml, and set on resource
    resource = new Resource();
    organisation = new Organisation();
    organisation.setName("NHM");
    UUID organisationKey = UUID.randomUUID();
    organisation.setKey(organisationKey.toString());
    // mock organisation lookup by key
    when(mockRegistrationManager.get(any(UUID.class))).thenReturn(organisation);
    resource.setOrganisation(organisation);

    resource.setCoreType(Resource.CoreRowType.CHECKLIST.toString());
    resource.setUpdateFrequency(MaintenanceUpdateFrequency.ANNUALLY.toString());

    eml = EmlFactory.build(FileUtils.classpathStream("data/eml.xml"));
    resource.setEml(eml);

    // create incomplete Agent (no last name, org name, or position)
    badAgent = new Agent();
    badAgent.setFirstName("John");
  }

  @Test
  public void testInteger() {
    assertFalse(EmlValidator.isValidInteger("0.1"));
    assertFalse(EmlValidator.isValidInteger("1,1"));
    assertFalse(EmlValidator.isValidInteger("gbif"));
    assertFalse(EmlValidator.isValidInteger("0-0"));
    assertFalse(EmlValidator.isValidInteger("."));
    assertFalse(EmlValidator.isValidInteger(" "));
    assertFalse(EmlValidator.isValidInteger("1 1"));
    assertFalse(EmlValidator.isValidInteger("12 alpha"));
    assertTrue(EmlValidator.isValidInteger("0"));
    assertTrue(EmlValidator.isValidInteger("-1"));
    assertTrue(EmlValidator.isValidInteger("123445556"));
  }

  @Test
  public void testPhone() {
    assertTrue(EmlValidator.isValidPhoneNumber("4916213056"));
    assertTrue(EmlValidator.isValidPhoneNumber("49 162 130 5624 - 0"));
    assertTrue(EmlValidator.isValidPhoneNumber("0049 (162) 130 5624 - 0"));
    assertTrue(EmlValidator.isValidPhoneNumber("+49 (162) 130 5624 - 0"));
    assertTrue(EmlValidator.isValidPhoneNumber("001/432/4342321233"));
    assertTrue(EmlValidator.isValidPhoneNumber("+49 (30) 567-9876 ext 55"));
    assertTrue(EmlValidator.isValidPhoneNumber("+49 (30) 999-0000 Ext. 55"));
    assertTrue(EmlValidator.isValidPhoneNumber("3210049,33"));
    assertTrue(EmlValidator.isValidPhoneNumber("32134214."));
    // bad numbers
    assertFalse(EmlValidator.isValidPhoneNumber("675343545 && 788789977"));
    assertFalse(EmlValidator.isValidPhoneNumber("*45 2117 8990"));
  }

  @Test
  public void testURL() {
    assertNull(EmlValidator.formatURL(null));
    assertNull(EmlValidator.formatURL("- - - "));
    assertNull(EmlValidator.formatURL("//**##"));
    assertNull(EmlValidator.formatURL("      "));
    assertNull(EmlValidator.formatURL("ftp://ftp.gbif.org //h"));
    assertNotNull(EmlValidator.formatURL("www.gbif.com"));
    assertEquals("http://www.gbif.com", EmlValidator.formatURL("www.gbif.com"));
    assertEquals("http://gbif.com", EmlValidator.formatURL("gbif.com"));
    assertNotNull(EmlValidator.formatURL("torrent://www.gbif.org"));
    assertNotNull(EmlValidator.formatURL("ftp://ftp.gbif.org"));
    assertNotNull(EmlValidator.formatURL("http://www.gbif.org"));
    assertNotNull(EmlValidator.formatURL("hhttp://ipt.sibcolombia.net/iavh/resource.do?r=flora_tame_arauca_2013"));
  }

  @Test
  public void testURI() {
    assertFalse(EmlValidator.isWellFormedURI(null));
    assertFalse(EmlValidator.isWellFormedURI("http://ipt.bio.aq/resource.do?r=fossil_ diversity_ of_ the_ Early_ Cr"));
    assertFalse(EmlValidator.isWellFormedURI("//**##"));
    assertFalse(EmlValidator.isWellFormedURI("      "));
    assertFalse(EmlValidator.isWellFormedURI("ftp://ftp.gbif.org //h"));
    assertTrue(EmlValidator.isWellFormedURI("www.gbif.com"));
    assertTrue(EmlValidator.isWellFormedURI("torrent://www.gbif.org"));
    assertTrue(EmlValidator.isWellFormedURI("ftp://ftp.gbif.org"));
    assertTrue(EmlValidator.isWellFormedURI("http://www.gbif.org"));
  }

  @Test
  public void testBasicPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testBasicPartTitleMissing() {
    // invalid
    eml.setTitle(null);
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testBasicPartDescriptionMissing() {
    // invalid
    eml.setDescription("");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    eml.setDescription("shrt");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    // valid
    eml.setDescription("long_enough");
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testBasicPartDescriptionWithMarkup() {
    // invalid - tags and &nbsp; are not counted towards the length
    eml.setDescription("<p></p>");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    eml.setDescription("<p>shrt</p>");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    eml.setDescription("&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    // invalid - not well-formed
    eml.setDescription("<p>unclosed long enough");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    // valid
    eml.setDescription("<para>long enough</para>");
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  /**
   * The license is one GBIF supports, as the license dropdown only offers those: an uploaded or imported EML can have
   * another one. A license without a URL is recognised by the name of a license the IPT offers.
   */
  @Test
  public void testBasicPartIntellectualRightsNotGbifSupported() {
    eml.setIntellectualRights(
      "This work is licensed under a <a href=\"http://creativecommons.org/licenses/by-sa/4.0/legalcode\">Creative Commons Attribution-ShareAlike (CC-BY-SA) 4.0 License</a>.");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    eml.setIntellectualRights("All rights reserved.");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    // without a URL, an IPT license name
    eml.setIntellectualRights(
      "To the extent possible under law, the publisher has waived all rights to these data and has dedicated them to the Public Domain (CC0 1.0).");
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testBasicPartIntellectualRightsMissing() {
    // invalid
    eml.setIntellectualRights("");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    // valid
    eml.setIntellectualRights("This work is licensed under a <a href=\"http://creativecommons.org/licenses/by/4.0/legalcode\">Creative Commons Attribution (CC-BY 4.0) License</a>.");
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    eml.setIntellectualRights(
      "This work is licensed under a <a href=\"http://creativecommons.org/licenses/by/4.0/legalcode\">Creative Commons Attribution (CC-BY) 4.0 License</a>.");
    assertTrue(validator.isValid(resource, MetadataSection.METHODS_SECTION));
  }

  @Test
  public void testBasicPartPublishingOrganisationMissing() {
    // valid - organisation is no more part of the basic metadata
    resource.setOrganisation(null);
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testBasicPartCoreTypeMissing() {
    // invalid
    resource.setCoreType(null);
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    // valid
    resource.setCoreType(Resource.CoreRowType.OCCURRENCE.toString());
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testBasicPartUpdateFrequencyMissing() {
    // valid, because will set to default "unkown"
    eml.setUpdateFrequency(null);
    resource.setUpdateFrequency(null);
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    assertEquals("unknown", eml.getUpdateFrequency().getIdentifier());

    // valid, because will reuse auto-publishing interval as update frequency
    eml.setUpdateFrequency(null);
    resource.setUpdateFrequency(MaintenanceUpdateFrequency.DAILY.getIdentifier());
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    assertEquals("daily", eml.getUpdateFrequency().getIdentifier());
  }

  @Test
  public void testBasicPartDefaultsSet() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    eml.setLanguage(null);
    eml.setMetadataLanguage(null);
    eml.setUpdateFrequency(null);
    resource.setUpdateFrequency(null);
    resource.setEml(eml);
    resource.setCoreType(Resource.CoreRowType.OCCURRENCE.toString());
    // still valid
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    // defaults correct?
    assertEquals("eng", resource.getEml().getLanguage());
    assertEquals("eng", resource.getEml().getMetadataLanguage());
    assertEquals("unknown", eml.getUpdateFrequency().getIdentifier());
  }

  /**
   * Tests that aN EML file with coordinates that use ',' as decimal separator is interpreted incorrectly as world bbox.
   */
  @Test
  public void testDecimalGeographicIssues() {
    try {
      Eml emlWithIssues = EmlFactory.build(FileUtils.classpathStream("data/emlGeographicIssues.xml"));
      assertEquals(emlWithIssues.getGeospatialCoverages().get(0).getBoundingCoordinates(), BBox.newWorldInstance());
    } catch (IOException | SAXException e) {
      fail();
    } catch (ParserConfigurationException e) {
      e.printStackTrace();
    }
  }

  /**
   * The Basic section requires at least one contact. This test ensures the validation for contact is working
   * checking that each contact has a last name and if a user id has been specified, that it contains both parts:
   * directory and identifier.
   */
  @Test
  public void testBasicPartContactIncomplete() {
    // invalid
    eml.addContact(badAgent);
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    badAgent.setLastName("Smith");
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));

    // no user ids to begin
    assertTrue(badAgent.getUserIds().isEmpty());

    // set invalid user id, because it doesn't contain directory
    UserId invalidId = new UserId("", "1234-5678-9101-1213");
    badAgent.getUserIds().add(invalidId);
    assertFalse(badAgent.getUserIds().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    // make user id valid by setting its directory
    badAgent.getUserIds().get(0).setDirectory("http://orcid.org");
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));

    // clear user ids
    badAgent.getUserIds().clear();
    assertTrue(badAgent.getUserIds().isEmpty());

    // this time, set invalid user id, because it doesn't contain identifier
    invalidId = new UserId("http://orcid.org", "");
    badAgent.getUserIds().add(invalidId);
    assertFalse(badAgent.getUserIds().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    // make user id valid by setting its identifier
    badAgent.getUserIds().get(0).setIdentifier("1234-5678-9101-1213");
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
  }

  /**
   * The validation report lists errors away from their field, so an email reason ("Missing domain") says it's about
   * the email.
   */
  @Test
  public void testInvalidEmailMessageNamesTheField() {
    Agent agent = new Agent();
    agent.setLastName("Smith");
    agent.addEmail("not-an-email");
    eml.addContact(agent);
    int index = eml.getParties().size() - 1;

    SectionErrorCollector ec = new SectionErrorCollector();
    ec.setCurrentSection(MetadataSection.CONTACTS_SECTION);
    validator.validate(resource, MetadataSection.CONTACTS_SECTION, ec, ECHO_I18N);

    List<ActionValidationResult.FieldError> errors =
        ec.getResult().get(MetadataSection.CONTACTS_SECTION.toString()).getFieldErrors();
    ActionValidationResult.FieldError email = errors.stream()
        .filter(e -> e.getField().equals("eml.parties[" + index + "].agent.email[0]"))
        .findFirst()
        .orElseThrow();
    assertEquals("validation.email.invalid.reason(validation.email.error.domain.missingFinal)", email.getMessage());
  }

  private static final I18n ECHO_I18N = new I18n() {
    @Override
    public String getText(String key) {
      return key;
    }

    @Override
    public String getText(String key, String... args) {
      return key + "(" + String.join(",", args) + ")";
    }
  };

  /** The contacts' field errors of the last party added, as "field: message". */
  private List<String> lastPartyErrors(Agent agent) {
    eml.addContact(agent);
    String path = "eml.parties[" + (eml.getParties().size() - 1) + "].agent.";
    SectionErrorCollector ec = new SectionErrorCollector();
    ec.setCurrentSection(MetadataSection.CONTACTS_SECTION);
    validator.validate(resource, MetadataSection.CONTACTS_SECTION, ec, ECHO_I18N);
    return ec.getResult().get(MetadataSection.CONTACTS_SECTION.toString()).getFieldErrors().stream()
        .filter(e -> e.getField().startsWith(path))
        .map(e -> e.getField().substring(path.length()) + ": " + e.getMessage())
        .collect(java.util.stream.Collectors.toList());
  }

  /** Any of last name, organization and position is enough, so none of them is reported as required on its own. */
  @Test
  public void testNameRuleSaysOneOfThree() {
    Agent nobody = new Agent();
    nobody.addEmail("someone@example.org");
    assertEquals(List.of(
        "lastName: validation.lastname.organisation.position",
        "organisation: validation.lastname.organisation.position",
        "position: validation.lastname.organisation.position"), lastPartyErrors(nobody));
  }

  /** A first name already asks for the last name; the one-of-three rule isn't added on top. */
  @Test
  public void testNameRuleWithFirstNameAsksForLastNameOnly() {
    Agent john = new Agent();
    john.setFirstName("John");
    assertEquals(List.of("lastName: validation.firstname.lastname"), lastPartyErrors(john));
  }

  /** A first name asks for the last name; it isn't also counted as someone without any name. */
  @Test
  public void testNameRuleWithFirstNameIsNotASectionError() {
    Agent john = new Agent();
    john.setFirstName("John");
    eml.addContact(john);
    SectionErrorCollector ec = new SectionErrorCollector();
    ec.setCurrentSection(MetadataSection.CONTACTS_SECTION);
    validator.validate(resource, MetadataSection.CONTACTS_SECTION, ec, ECHO_I18N);
    assertFalse(ec.getResult().get(MetadataSection.CONTACTS_SECTION.toString()).getActionErrors()
        .contains("validation.lastname.organisation.position"));
  }

  /** Spaces around a one-letter organization don't make it long enough. */
  @Test
  public void testNameRuleSpacedOrganisationIsTooShort() {
    Agent org = new Agent();
    org.setOrganisation(" X");
    assertEquals(List.of("organisation: validation.short(eml.contact.organisation,2)"), lastPartyErrors(org));
  }

  /** A one-letter organization is there, just too short. */
  @Test
  public void testNameRuleShortOrganisationIsTooShortOnly() {
    Agent org = new Agent();
    org.setOrganisation("X");
    assertEquals(List.of("organisation: validation.short(eml.contact.organisation,2)"), lastPartyErrors(org));
  }

  /**
   * The Basic section requires at least one creator. This test ensures the validation for creator is working
   * checking that each creator has a last name and if a user id has been specified, that it contains both parts:
   * directory and identifier.
   */
  @Test
  public void testBasicPartCreatorIncomplete() {
    // invalid
    eml.addCreator(badAgent);
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    badAgent.setLastName("Smith");
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));

    // no user ids to begin
    assertTrue(badAgent.getUserIds().isEmpty());

    // set invalid user id, because it doesn't contain directory
    UserId invalidId = new UserId("", "1234-5678-9101-1213");
    badAgent.getUserIds().add(invalidId);
    assertFalse(badAgent.getUserIds().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    // make user id valid by setting its directory
    badAgent.getUserIds().get(0).setDirectory("http://orcid.org");
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));

    // clear user ids
    badAgent.getUserIds().clear();
    assertTrue(badAgent.getUserIds().isEmpty());

    // this time, set invalid user id, because it doesn't contain identifier
    invalidId = new UserId("http://orcid.org", "");
    badAgent.getUserIds().add(invalidId);
    assertFalse(badAgent.getUserIds().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    // make user id valid by setting its identifier
    badAgent.getUserIds().get(0).setIdentifier("1234-5678-9101-1213");
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
  }

  /**
   * The Basic section requires at least one metadata provider. This test ensures the validation for metadata provider
   * is working checking that each metadata provider has a last name and if a user id has been specified, that it
   * contains both parts: directory and identifier.
   */
  @Test
  public void testBasicPartMetaProviderIncomplete() {
    // invalid
    eml.addMetadataProvider(badAgent);
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    badAgent.setLastName("Smith");
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));

    // no user ids to begin
    assertTrue(badAgent.getUserIds().isEmpty());

    // set invalid user id, because it doesn't contain directory
    UserId invalidId = new UserId("", "1234-5678-9101-1213");
    badAgent.getUserIds().add(invalidId);
    assertFalse(badAgent.getUserIds().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    // make user id valid by setting its directory
    badAgent.getUserIds().get(0).setDirectory("http://orcid.org");
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));

    // clear user ids
    badAgent.getUserIds().clear();
    assertTrue(badAgent.getUserIds().isEmpty());

    // this time, set invalid user id, because it doesn't contain identifier
    invalidId = new UserId("http://orcid.org", "");
    badAgent.getUserIds().add(invalidId);
    assertFalse(badAgent.getUserIds().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
    // make user id valid by setting its identifier
    badAgent.getUserIds().get(0).setIdentifier("1234-5678-9101-1213");
    assertTrue(validator.isValid(resource, MetadataSection.CONTACTS_SECTION));
  }

  @Test
  public void testGeoPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  @Test
  public void testGeoPartDescriptionIncomplete() {
    // invalid
    eml.getGeospatialCoverages().get(0).setDescription("");
    assertFalse(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  @Test
  public void testGeoPartBoundingBoxIncomplete() {
    // invalid
    BBox box = new BBox();
    box.getMin().setLongitude(null);
    eml.getGeospatialCoverages().get(0).setBoundingCoordinates(box);
    assertFalse(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  // a box as the form posts it: corners as entered, not reordered like BBox(Point, Point) does
  private static BBox box(Double south, Double west, Double north, Double east) {
    BBox box = new BBox();
    box.getMin().setLatitude(south);
    box.getMin().setLongitude(west);
    box.getMax().setLatitude(north);
    box.getMax().setLongitude(east);
    return box;
  }

  @Test
  public void testGeoPartSecondAreaChecked() {
    // every area is checked, not only the first (#3317)
    GeospatialCoverage second = new GeospatialCoverage();
    second.setBoundingCoordinates(box(53.0, 4.7, 53.5, 5.4));
    eml.addGeospatialCoverage(second);
    assertFalse(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
    second.setDescription("Western Wadden Sea islands");
    assertTrue(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
    assertEquals(2, eml.getGeospatialCoverages().size());
  }

  @Test
  public void testGeoPartSouthNorthSwapped() {
    eml.getGeospatialCoverages().get(0).setBoundingCoordinates(box(50.0, 4.0, 40.0, 6.0));
    assertFalse(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  @Test
  public void testGeoPartEmptyAreaDropped() {
    // an area with nothing entered is removed, the others stay
    GeospatialCoverage empty = new GeospatialCoverage();
    empty.setBoundingCoordinates(box(null, null, null, null));
    eml.getGeospatialCoverages().add(0, empty);
    assertTrue(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
    assertEquals(1, eml.getGeospatialCoverages().size());
  }

  @Test
  public void testTaxCovPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  @Test
  public void testTaxCovPartScientificNameIncomplete() {
    // invalid
    eml.getTaxonomicCoverages().get(0).getTaxonKeywords().get(0).setScientificName(null);
    assertFalse(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  @Test
  public void testTempCovPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  @Test
  public void testTempCovPartRangeIncomplete() {
    // invalid
    eml.getTemporalCoverages().get(0).setStartDate(null);
    eml.getTemporalCoverages().get(0).setEndDate(new Date());
    assertFalse(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  @Test
  public void testTempCovPartSingleDateIncomplete() {
    // 1st is empty, but next 3 aren't = INVALID
    eml.getTemporalCoverages().get(0).setStartDate(null);
    eml.getTemporalCoverages().get(0).setEndDate(null);
    eml.getTemporalCoverages().get(0).setFormationPeriod(null);
    eml.getTemporalCoverages().get(0).setLivingTimePeriod(null);
    assertFalse(validator.isValid(resource, MetadataSection.COVERAGE_SECTION));
  }

  @Test
  public void testKeywordsPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testKeywordsPartThesaurusIncomplete() {
    // invalid
    eml.getKeywords().get(0).setKeywordThesaurus(null);
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testKeywordsPartKeywordListIncomplete() {
    // invalid
    eml.getKeywords().get(0).setKeywords(new ArrayList<>());
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testProjectPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
  }

  @Test
  public void testProjectPartTitleIncomplete() {
    // invalid
    eml.getProject().setTitle(null);
    assertFalse(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
  }

  @Test
  public void testProjectPartPersonnelMissing() {
    assertNotNull(eml.getProject().getTitle());
    eml.getProject().getPersonnel().clear();
    assertTrue(eml.getProject().getPersonnel().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
  }

  @Test
  public void testProjectPartPersonnelNameIncomplete() {
    assertNotNull(eml.getProject().getTitle());
    eml.getProject().getPersonnel().clear();
    assertTrue(eml.getProject().getPersonnel().isEmpty());
    // invalid, because agent is missing last name
    eml.getProject().addProjectPersonnel(badAgent);
    assertFalse(eml.getProject().getPersonnel().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
  }

  /**
   * The Project section requires at least one personnel. This test ensures the validation for personnel is working
   * checking that each personnel has a last name and if a user id has been specified, that it contains both parts:
   * directory and identifier.
   */
  @Test
  public void testProjectPartPersonnelUseridIncomplete() {
    assertNotNull(eml.getProject().getTitle());
    assertEquals(1, eml.getProject().getPersonnel().size());
    Agent personnel = eml.getProject().getPersonnel().get(0);
    // no user ids to begin
    assertTrue(personnel.getUserIds().isEmpty());

    // set invalid user id, because it doesn't contain directory
    UserId invalidId = new UserId("", "1234-5678-9101-1213");
    personnel.getUserIds().add(invalidId);
    assertFalse(personnel.getUserIds().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
    // make user id valid by setting its directory
    personnel.getUserIds().get(0).setDirectory("http://orcid.org");
    assertTrue(validator.isValid(resource, MetadataSection.PROJECT_SECTION));

    // clear user ids
    personnel.getUserIds().clear();
    assertTrue(personnel.getUserIds().isEmpty());

    // this time, set invalid user id, because it doesn't contain identifier
    invalidId = new UserId("http://orcid.org", "");
    personnel.getUserIds().add(invalidId);
    assertFalse(personnel.getUserIds().isEmpty());
    assertFalse(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
    // make user id valid by setting its identifier
    personnel.getUserIds().get(0).setIdentifier("1234-5678-9101-1213");
    assertTrue(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
  }

  /**
   * Every identifier of a personnel is checked, not only the first one.
   */
  @Test
  public void testProjectPartPersonnelSecondUseridIncomplete() {
    Agent personnel = eml.getProject().getPersonnel().get(0);
    personnel.getUserIds().add(new UserId("https://orcid.org/", "0000-0002-1825-0097"));
    assertTrue(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
    // second user id without directory
    personnel.getUserIds().add(new UserId("", "Q42"));
    assertFalse(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
  }

  /**
   * An award or related project on its own makes the page count as filled in, so it is validated (and a project
   * without title, which the EML leaves out entirely, is reported).
   */
  @Test
  public void testProjectPartOnlyAward() {
    eml.setProject(new Project());
    assertTrue(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
    ProjectAward award = new ProjectAward();
    award.setTitle("Award");
    award.setFunderName("Funder");
    eml.getProject().addAward(award);
    assertFalse(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
  }

  @Test
  public void testProjectPartOnlyRelatedProject() {
    eml.setProject(new Project());
    Project related = new Project();
    related.setTitle("Related");
    eml.getProject().addRelatedProject(related);
    assertFalse(validator.isValid(resource, MetadataSection.PROJECT_SECTION));
  }

  @Test
  public void testMethodsPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.METHODS_SECTION));
  }

  @Test
  public void testMethodsPartStudyExtentIncomplete() {
    // invalid
    eml.setSampleDescription("Non empty");
    eml.setStudyExtent("");
    assertFalse(validator.isValid(resource, MetadataSection.METHODS_SECTION));
  }

  @Test
  public void testMethodsPartSampleDescriptionIncomplete() {
    // invalid
    eml.setSampleDescription("");
    eml.setStudyExtent("Non empty");
    assertFalse(validator.isValid(resource, MetadataSection.METHODS_SECTION));
  }

  @Test
  public void testMethodsPartStepIncomplete() {
    // invalid
    eml.getMethodSteps().set(0, "");
    assertFalse(validator.isValid(resource, MetadataSection.METHODS_SECTION));
  }

  @Test
  public void testMethodsPartSamplingWithoutStep() {
    // invalid: EML methods need at least one method step
    eml.getMethodSteps().clear();
    eml.setStudyExtent("Non empty");
    eml.setSampleDescription("Non empty");
    assertFalse(validator.isValid(resource, MetadataSection.METHODS_SECTION));
  }

  @Test
  public void testMethodsPartQualityControlWithoutStep() {
    // invalid: EML methods need at least one method step
    eml.getMethodSteps().clear();
    eml.setStudyExtent(null);
    eml.setSampleDescription(null);
    eml.setQualityControl("Non empty");
    assertFalse(validator.isValid(resource, MetadataSection.METHODS_SECTION));
  }

  @Test
  public void testMethodsPartEmpty() {
    // valid: nothing entered at all
    eml.getMethodSteps().clear();
    eml.setStudyExtent(null);
    eml.setSampleDescription(null);
    eml.setQualityControl(null);
    assertTrue(validator.isValid(resource, MetadataSection.METHODS_SECTION));
  }

  @Test
  public void testCitationsPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testCitationsPartCitationMissing() {
    // invalid
    eml.getCitation().setCitation("");
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
    eml.getCitation().setCitation(null);
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testCitationIdentifiersInvalid() {
    // valid identifiers 2 - 100
    eml.getCitation().setIdentifier(RandomStringUtils.randomAlphabetic(2));
    assertTrue(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
    eml.getCitation().setIdentifier(RandomStringUtils.randomAlphabetic(100));
    assertTrue(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
    eml.getCitation().setIdentifier(RandomStringUtils.randomAlphabetic(75));
    assertTrue(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
    eml.getCitation().setIdentifier(RandomStringUtils.randomAlphabetic(110));
    assertTrue(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
    // invalid identifiers less than 2, or greater than 100
    eml.getCitation().setIdentifier("a");
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
    eml.getCitation().setIdentifier(RandomStringUtils.randomAlphabetic(210));
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testCitationsPartBiblioCitationMissing() {
    // invalid
    eml.getBibliographicCitations().get(0).setCitation(null);
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testCollectionPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.COLLECTIONS_SECTION));
  }

  @Test
  public void testCollectionPartCollectionNameIncomplete() {
    // invalid
    Collection collection = new Collection();
    collection.setCollectionName(null);
    eml.addCollection(collection);
    assertFalse(validator.isValid(resource, MetadataSection.COLLECTIONS_SECTION));
  }

  @Test
  public void testCollectionPartCollectionIdIncompleteButValid() {
    // valid
    Collection collection = new Collection();
    collection.setCollectionName("Birds");
    collection.setCollectionId(null);
    eml.addCollection(collection);
    assertTrue(validator.isValid(resource, MetadataSection.COLLECTIONS_SECTION));
  }

  @Test
  public void testCollectionPartParentCollectionIdIncompleteButValid() {
    // valid
    Collection collection = new Collection();
    collection.setCollectionName("Birds");
    collection.setParentCollectionId(null);
    eml.addCollection(collection);
    assertTrue(validator.isValid(resource, MetadataSection.COLLECTIONS_SECTION));
  }

  @Test
  public void testCollectionCuratorialIncomplete() {
    // invalid - doesn't exceed min length 2
    eml.getJgtiCuratorialUnits().get(0).setUnitType("m");
    assertFalse(validator.isValid(resource, MetadataSection.COLLECTIONS_SECTION));
  }

  @Test
  public void testPhysicalPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testPhysicalPartDistributionUrlInvalid() {
    // invalid
    eml.getPhysicalData().get(0).setDistributionUrl("[hppt]");
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testPhysicalPartNameIncomplete() {
    // invalid
    eml.getPhysicalData().get(0).setName(null);
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testPhysicalCharSetIncomplete() {
    // invalid
    eml.getPhysicalData().get(0).setCharset(null);
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testPhysicalDistributionIncomplete() {
    // invalid
    eml.getPhysicalData().get(0).setDistributionUrl(null);
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testPhysicalFormatIncomplete() {
    // invalid
    eml.getPhysicalData().get(0).setFormat(null);
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testPhysicalResourceHomepageInvalid() {
    // invalid
    eml.setDistributionUrl("[]");
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testAdditionalPart() {
    // valid
    assertTrue(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  @Test
  public void testAdditionalPartAlternateIdIncomplete() {
    // invalid
    eml.getAlternateIdentifiers().set(0, "1");
    assertFalse(validator.isValid(resource, MetadataSection.CITATIONS_SECTION));
  }

  /**
   * All sections of new Eml instance are empty, except the basic mandatory elements. Validation is skipped for each
   * section other than the basic metadata section, and the document is valid.
   */
  @Test
  public void testAreAllSectionsValid() {
    Resource resource = new Resource();
    Eml empty = new Eml();
    resource.setEml(empty);

    // populate basic mandatory elements
    Organisation organisation = new Organisation();
    organisation.setName("NHM");
    organisation.setKey(UUID.randomUUID().toString());
    resource.setOrganisation(organisation);

    resource.setCoreType(Resource.CoreRowType.CHECKLIST.toString());
    resource.setUpdateFrequency(MaintenanceUpdateFrequency.ANNUALLY.toString());

    empty.setTitle("Title");
    empty.setDescription("Description");
    empty.setMetadataLanguage(Language.FRENCH.getIso3LetterCode());
    empty.setLanguage(Language.SPANISH.getIso3LetterCode());
    empty.setIntellectualRights("This work is licensed under a <a href=\"http://creativecommons.org/licenses/by/4.0/legalcode\">Creative Commons Attribution (CC-BY 4.0) License</a>.");

    Agent agent = new Agent();
    agent.setLastName("Smith");
    empty.addContact(agent);
    empty.addCreator(agent);
    empty.addMetadataProvider(agent);

    assertTrue(validator.areAllSectionsValid(resource, new SectionErrorCollector(), new StrutsI18n(action)));
  }

  @Test
  public void testDocBookPurposeIsValidated() {
    eml.setPurpose("<para>Purpose</para>");
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));

    // a section needs at least one paragraph
    eml.setPurpose("<section><title>Title</title></section>");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testDescriptionOfNoBreakSpacesIsMissing() {
    eml.setDescription("<para>\u00A0\u00A0\u00A0\u00A0\u00A0\u00A0</para>");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  @Test
  public void testSimplifyDocBookValidationErrorMessageKeepsElementNames() {
    String message = "org.xml.sax.SAXParseException; lineNumber: 1; columnNumber: 297; cvc-complex-type.2.4.a: "
        + "Invalid content was found starting with element 'citetitle'. One of '{para, section}' is expected.";
    assertEquals("Invalid content was found starting with element 'citetitle'. One of '{para, section}' is expected.",
        EmlValidator.simplifyDocBookValidationErrorMessage(message));
  }

  @Test
  public void testTranslatedDescriptionNeedsTheMetadataLanguage() {
    eml.setMetadataLanguage("eng");
    // valid: one section per language, validated against the GBIF profile
    eml.setDescription("<section xml:lang=\"en\"><para>long enough</para><section><title>Methods</title>"
        + "<para>How</para></section></section><section xml:lang=\"es\"><para>bastante largo</para></section>");
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    // translations are optional, the metadata language is not
    eml.setDescription("<section xml:lang=\"es\"><para>bastante largo</para></section>");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
    eml.setDescription("<section xml:lang=\"en\"><para>shrt</para></section>"
        + "<section xml:lang=\"es\"><para>bastante largo</para></section>");
    assertFalse(validator.isValid(resource, MetadataSection.BASIC_SECTION));
  }

  /**
   * Several parties with the same problem give one action error each, not one per party; the field errors still mark
   * every party.
   */
  @Test
  public void testContactsActionErrorsReportedOnce() {
    // two parties without a role, both also without any name: no last name, organisation, position or first name (a
    // first name asks for the last name instead)
    for (int i = 0; i < 2; i++) {
      Agent agent = new Agent();
      agent.addEmail("nameless" + i + "@example.org");
      eml.getParties().add(new Party(agent));
    }
    int firstIndex = eml.getParties().size() - 2;

    List<String> actionErrors = new ArrayList<>();
    List<String> fieldErrors = new ArrayList<>();
    ErrorCollector ec = new ErrorCollector() {
      public void addFieldError(String field, String msg) {
        fieldErrors.add(field);
      }

      public void addActionError(String msg) {
        actionErrors.add(msg);
      }

      public void addActionWarning(String msg) {
      }

      public boolean hasActionErrors() {
        return !actionErrors.isEmpty();
      }

      public boolean hasFieldErrors() {
        return !fieldErrors.isEmpty();
      }

      public boolean hasErrors() {
        return hasActionErrors() || hasFieldErrors();
      }
    };
    I18n keys = new I18n() {
      public String getText(String key) {
        return key;
      }

      public String getText(String key, String... args) {
        return key;
      }
    };

    validator.validate(resource, MetadataSection.CONTACTS_SECTION, ec, keys);

    assertEquals(1, actionErrors.stream().filter("eml.party.role.required"::equals).count());
    assertEquals(1, actionErrors.stream().filter("validation.lastname.organisation.position"::equals).count());
    for (int index = firstIndex; index < firstIndex + 2; index++) {
      assertTrue(fieldErrors.contains("eml.parties[" + index + "].associatedPartyRoles"));
      assertTrue(fieldErrors.contains("eml.parties[" + index + "].agent.lastName"));
    }
  }

  /**
   * Bulk and auto-publishing share one validator, which several threads can use at the same time (#3434).
   */
  @Test
  public void testValidMetadataCheckedBySeveralThreads() throws Exception {
    assertTrue(validator.isValid(resource, MetadataSection.BASIC_SECTION));

    ExecutorService executor = Executors.newFixedThreadPool(4);
    try {
      Callable<Boolean> check = () -> validator.isValid(resource, MetadataSection.BASIC_SECTION);
      int refused = 0;
      for (Future<Boolean> valid : executor.invokeAll(Collections.nCopies(100, check))) {
        if (!valid.get()) {
          refused++;
        }
      }
      assertEquals(0, refused);
    } finally {
      executor.shutdownNow();
    }
  }
}
