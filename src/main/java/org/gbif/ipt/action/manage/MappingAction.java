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
package org.gbif.ipt.action.manage;

import org.gbif.dwc.ArchiveField.DataType;
import org.gbif.dwc.terms.Term;
import org.gbif.dwc.terms.TermFactory;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.model.ExtensionMapping;
import org.gbif.ipt.model.ExtensionProperty;
import org.gbif.ipt.model.PhylogeneticTreeFile;
import org.gbif.ipt.model.PropertyMapping;
import org.gbif.ipt.model.RecordFilter;
import org.gbif.ipt.model.RecordFilter.Comparator;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.SourceWithHeader;
import org.gbif.ipt.service.SourceException;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.manage.PhylogeneticTreeManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.struts2.RequirePost;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.validation.ExtensionMappingValidator;
import org.gbif.ipt.validation.ExtensionMappingValidator.ValidationStatus;

import jakarta.inject.Inject;
import java.io.IOException;
import java.io.Serial;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.interceptor.parameter.StrutsParameter;
import org.apache.struts2.interceptor.ValidationErrorAware;

import lombok.Getter;
import lombok.Setter;

import static org.gbif.ipt.config.Constants.CANCEL;

/**
 * A rather complex action that deals with a single mapping configuration.
 * The {@link MappingAction#prepare} method does a lot of work.
 * For initial GET requests linked from the overview the {@link MappingAction#prepare} method decides on the result name, i.e. which
 * template to call.
 * We don't use any regular validation here but only raise warnings to the user.
 * So the {@link MappingAction#save} method is always executed for POST requests, but not for GETs.
 * Please don't add any action errors as this will trigger the validation interceptor and causes problems, use
 * {@link MappingAction#addActionWarning} instead.
 */
public class MappingAction extends ManagerBaseAction implements ValidationErrorAware {

  @Serial
  private static final long serialVersionUID = -831969146160030857L;

  /**
   * The mapping.* parameters the mapping form submits. The mapping holds the live source and the shared extension,
   * so any other mapping.* parameter is refused.
   */
  private static final Set<String> MAPPING_PARAMETERS = Set.of(
      "mapping.idColumn",
      "mapping.idSuffix",
      "mapping.filter.column",
      "mapping.filter.comparator",
      "mapping.filter.filterTime",
      "mapping.filter.param");

  private static final Logger LOG = LogManager.getLogger(MappingAction.class);

  private static final Pattern NORM_TERM = Pattern.compile("[^a-zA-Z0-9:]+");

  public static final String DC_NAMESPACE = "http://purl.org/dc/elements/1.1";
  public static final String DC_TERMS_NAMESPACE = "http://purl.org/dc/terms";
  public static final String DWC_NAMESPACE = "https://dwc.tdwg.org/terms";
  public static final String DC_PREFIX = "dc:";
  public static final String DC_TERMS_PREFIX = "dcterms:";
  public static final String DWC_PREFIX = "dwc:";

  private final ExtensionManager extensionManager;
  private final SourceManager sourceManager;
  private final VocabulariesManager vocabManager;
  // config
  @Setter
  private ExtensionMapping mapping;
  @Setter
  @Getter
  private List<String> columns = new ArrayList<>();
  @Getter
  private final Comparator[] comparators = Comparator.values();
  @Getter
  private List<String[]> peek;
  @Setter
  private List<PropertyMapping> fields;
  @Getter
  private final Map<String, Integer> fieldsTermIndices = new HashMap<>();
  @Getter
  private final Map<String, List<PropertyMapping>> fieldsByGroup = new LinkedHashMap<>();
  @Getter
  private final Map<String, Map<String, String>> vocabTerms = new HashMap<>();
  @Getter
  private ExtensionProperty coreid;
  @Setter
  @Getter
  private ExtensionProperty datasetId;
  @Setter
  @Getter
  private Integer mid;
  @Setter
  @Getter
  private PropertyMapping mappingCoreid;
  // fields the page filled in from matching column names on this visit, not saved yet (0 when none)
  private int automappedFields;
  @Setter
  @Getter
  private boolean doiUsedForDatasetId;
  private PhylogeneticTreeManager phylogeneticTreeManager;
  private List<String> phylogeneticTreeFileNames;

  // the problem with the record ID set up, e.g. line numbers for an extension without a matching core
  private String idProblem;

  @Inject
  public MappingAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      ResourceManager resourceManager,
      ExtensionManager extensionManager,
      SourceManager sourceManager,
      VocabulariesManager vocabManager) {
    super(textProvider, cfg, registrationManager, resourceManager);
    this.extensionManager = extensionManager;
    this.sourceManager = sourceManager;
    this.vocabManager = vocabManager;
  }

  /**
   * Validate the mapping and report any warning or errors, shown on the mapping page.
   */
  private void validateAndReport() {
    if (mapping.getSource() == null) {
      return;
    }

    // missing required fields and values of the wrong type are shown on the fields themselves (mapping.ftl),
    // the ID problem in the record ID section
    ExtensionMappingValidator validator = new ExtensionMappingValidator();
    ValidationStatus v = validator.validate(mapping, resource, peek, columns);
    if (v != null && !v.isValid()) {
      if (v.getIdProblem() != null) {
        idProblem = getText(v.getIdProblem(), v.getIdProblemParams());
      }
      // report columns that have been translated multiple times
      for (String columnName : v.getMultipleTranslationsForSameColumn()) {
        addActionError(getAlertText("validation.column.multipleTranslations", columnName));
      }
    }

    validatePhylogeneticTreeFileNames();
  }

  /**
   * For Phylogenetic Material Citation mappings, warn about tree file names that match no uploaded tree file:
   * specimens citing them won't be linked to the tree.
   */
  private void validatePhylogeneticTreeFileNames() {
    if (!isPhylogeneticMaterialCitationMapping()) {
      return;
    }
    PropertyMapping pm = mapping.getField(PhylogeneticTreeManager.FILE_NAME_TERM);
    if (pm == null) {
      return;
    }
    List<String> uploaded = getPhylogeneticTreeFileNames();
    if (uploaded.isEmpty()) {
      addActionWarning(getText("manage.mapping.phylogenies.noTrees"));
      return;
    }

    Set<String> values = new TreeSet<>();
    if (pm.getIndex() != null && pm.getIndex() >= 0) {
      try {
        for (String value : sourceManager.inspectColumn(mapping.getSource(), pm.getIndex(), 1000, 10000).values()) {
          // as in archive generation: translations first, then the default value for empty values
          if (pm.getTranslation() != null && pm.getTranslation().containsKey(value)) {
            value = pm.getTranslation().get(value);
          }
          values.add(StringUtils.isBlank(value) ? StringUtils.trimToEmpty(pm.getDefaultValue()) : value);
        }
      } catch (SourceException e) {
        LOG.warn("Failed to inspect tree file name column of source {}", mapping.getSource().getName(), e);
        return;
      }
    } else if (StringUtils.isNotBlank(pm.getDefaultValue())) {
      values.add(pm.getDefaultValue());
    }

    values.remove("");
    values.removeAll(uploaded);
    if (!values.isEmpty()) {
      List<String> unknown = new ArrayList<>(values);
      String shown = String.join(", ", unknown.subList(0, Math.min(10, unknown.size())))
          + (unknown.size() > 10 ? ", ..." : "");
      addActionWarning(getText("manage.mapping.phylogenies.unknownFiles",
          new String[]{shown, String.join(", ", uploaded)}));
    }
  }

  public boolean isPhylogeneticMaterialCitationMapping() {
    return mapping != null && mapping.getExtension() != null
        && PhylogeneticTreeManager.MATERIAL_CITATION_ROW_TYPE.equals(mapping.getExtension().getRowType());
  }

  /**
   * @return term whose constant value is chosen from the uploaded tree files
   */
  public String getPhylogeneticTreeFileNameTerm() {
    return PhylogeneticTreeManager.FILE_NAME_TERM;
  }

  /**
   * @return names of the resource's uploaded phylogenetic tree files
   */
  public List<String> getPhylogeneticTreeFileNames() {
    if (phylogeneticTreeFileNames == null) {
      phylogeneticTreeFileNames = (phylogeneticTreeManager == null || resource == null)
          ? Collections.emptyList()
          : phylogeneticTreeManager.list(resource).stream().map(PhylogeneticTreeFile::getName).toList();
    }
    return phylogeneticTreeFileNames;
  }

  @Inject
  public void setPhylogeneticTreeManager(PhylogeneticTreeManager phylogeneticTreeManager) {
    this.phylogeneticTreeManager = phylogeneticTreeManager;
  }

  /**
   * This method auto-maps a source's columns. First it tries to automap the mappingCoreId column, and then it tries
   * to automap the source's remaining fields against the core/extension.
   *
   * @return the number of terms that have been automapped
   */
  int automap() {
    // keep track of how many terms were automapped
    int automapped = 0;

    // start by trying to automap the mappingCoreId (occurrenceId/taxonId) to a column in source
    int idx1 = 0;
    for (String col : columns) {
      String normCol = normalizeColumnName(col);
      if (normCol != null && (
          termNormalizedPrefixedName(mappingCoreid.getTerm()).equalsIgnoreCase(normCol) ||
              TermFactory.normaliseTerm(mappingCoreid.getTerm().simpleName()).equalsIgnoreCase(normCol)
      )) {
        // mappingCoreId and mapping id column must both be set (and have the same index) to automap successfully.
        mappingCoreid.setIndex(idx1);
        mapping.setIdColumn(idx1);
        // we have automapped the core id column, so increment automapped counter and exit
        automapped++;
        break;
      }
      idx1++;
    }

    // next, try to automap the source's remaining columns against the extensions fields
    for (PropertyMapping f : fields) {
      int idx2 = 0;
      for (String col : columns) {
        String normCol = normalizeColumnName(col);
        if (normCol != null && (
            termNormalizedPrefixedName(f.getTerm()).equalsIgnoreCase(normCol) ||
                TermFactory.normaliseTerm(f.getTerm().simpleName()).equalsIgnoreCase(normCol)
        )) {
          f.setIndex(idx2);
          // we have automapped the term, so increment automapped counter and exit
          automapped++;
          break;
        }
        idx2++;
      }
    }

    return automapped;
  }

  @Override
  public String cancel() {
    // remove empty mapping on cancel
    if (mapping != null && mapping.getSource() == null && mapping.getFields().isEmpty()) {
      resource.deleteMapping(mapping);
      // save resource
      saveResource();
    }
    return CANCEL;
  }

  @Override
  @RequirePost
  public String delete() {
    if (notFound) {
      return NOT_FOUND;
    }
    if (resource.deleteMapping(mapping)) {
      addActionMessage(getAlertText("manage.mapping.deleted", id));
      // set mappings modified date
      resource.setMappingsModified(new Date());
      // save resource
      saveResource();
    } else {
      addActionMessage(getAlertText("manage.mapping.couldnt.delete", id));
    }
    return SUCCESS;
  }

  /**
   * @return list of columns in the source data that have not been mapped to field(s) yet, or an empty list if the
   * source data has no columns
   */
  public List<String> getNonMappedColumns() {
    List<String> mapped = new ArrayList<>();

    // return empty list if source data has no columns
    if (columns.isEmpty()) {
      return mapped;
    }

    // get list of all columns mapped to fields
    for (PropertyMapping field : fields) {
      if (field.getIndex() != null && field.getIndex() >= 0 && field.getIndex() < columns.size()) {
        String sourceColumn = columns.get(field.getIndex());
        if (sourceColumn != null) {
          mapped.add(sourceColumn);
        }
      }
    }

    // get column mapped to coreId field
    if (mappingCoreid.getIndex() != null && mappingCoreid.getIndex() >= 0 && mappingCoreid.getIndex() < columns.size()
        && columns.get(mappingCoreid.getIndex()) != null) {
      mapped.add(columns.get(mappingCoreid.getIndex()));
    }

    // return list all source columns excluding those mapped
    List<String> nonMapped = new ArrayList<>(columns);
    nonMapped.removeAll(mapped);
    return nonMapped;
  }

  /**
   * @return list of groups in extension that are redundant (are already included in the core extension)
   */
  public List<String> getRedundantGroups() {
    List<String> redundantGroups = new ArrayList<>();
    if (resource.getCoreRowType() != null
        && mapping != null
        && mapping.getExtension() != null
        && !resource.getCoreRowType().equalsIgnoreCase(mapping.getExtension().getRowType())) {
      Extension core = extensionManager.get(resource.getCoreRowType());
      redundantGroups = extensionManager.getRedundantGroups(mapping.getExtension(), core);
    }
    return redundantGroups;
  }

  /**
   * Normalizes an incoming column name so that it can later be compared against a ConceptTerm's simpleName.
   * This method converts the incoming string to lower case.
   *
   * @param col column name
   * @return the normalized column name, or null if the incoming name was null or empty
   */
  String normalizeColumnName(String col) {
    if (StringUtils.isNotBlank(col)) {
      col = NORM_TERM.matcher(col.toLowerCase()).replaceAll("");
      return col;
    }
    return null;
  }

  /**
   * Return term's prefixed with namespace name.
   * If namespace does not match any then simple name is returned.
   *
   * @param term term
   * @return term's normalized prefixed name
   */
  String termNormalizedPrefixedName(Term term) {
    String termNamespace = term.namespace().toString();

    if (termNamespace.startsWith(DC_NAMESPACE)) {
      return DC_PREFIX + TermFactory.normaliseTerm(term.simpleName());
    } else if (termNamespace.startsWith(DC_TERMS_NAMESPACE)) {
      return DC_TERMS_PREFIX + TermFactory.normaliseTerm(term.simpleName());
    } else if (termNamespace.startsWith(DWC_NAMESPACE)) {
      return DWC_PREFIX + TermFactory.normaliseTerm(term.simpleName());
    } else {
      return TermFactory.normaliseTerm(term.simpleName());
    }
  }

  @Override
  public void prepare() {
    super.prepare();

    // get mapping sequence id from parameters as setters are not called yet
    String midStr = StringUtils.trimToNull(req.getParameter("mid"));
    if (midStr != null) {
      // not a number: -1, which matches no mapping (404)
      mid = NumberUtils.toInt(midStr, -1);
    }
    // id is rowtype
    if (id != null) {
      // mapping id, i.e. list index for the given rowtype, is given
      if (mid == null) {
        Extension ext = extensionManager.get(id);
        if (ext != null) {
          mapping = new ExtensionMapping();
          mapping.setExtension(ext);
        }
        // The extension could have been null if:
        // 1. The user tried to add a core mapping with the select help option, no extension would have been found
        // 2. No extension could be retrieved for the id (rowtype)
        // The result should be the user stays on the overview page, and displays a warning informing them that they
        // need to perform another selection.
        else {
          addActionError(getText("manage.overview.DwC.Mappings.select.invalid"));
          defaultResult = "error";
        }
      } else {
        mapping = resource.getMapping(id, mid);
        if (mapping == null) {
          LOG.error("No mapping {} with index {} found!", id, mid);
          notFound("manage.404.mapping.title", "manage.404.mapping.body", resource.getShortname());
          return;
        }
        // an outdated extension is shown in the page heading (mapping.ftl): an action warning added here would be
        // carried by the redirect after delete, save or back onto the next page
      }
    } else {
      // worst case, just redirect to resource not found page
      notFound = true;
    }

    // skip if it's cancel request
    if (!cancel && !delete && mapping != null && mapping.getExtension() != null) {

      // is the source assigned yet?
      boolean sourceChosenNow = false;
      if (mapping.getSource() == null) {
        // get source parameter as setters are not called yet
        String source = StringUtils.trimToNull(req.getParameter("source"));
        Source src = source == null ? null : resource.getSource(source);
        if (src != null) {
          mapping.setSource(src);
          sourceChosenNow = true;
        } else if (mid == null) {
          // a new mapping is added together with its source (the "Add mapping" dialog on the overview)
          addActionError(getText("manage.mapping.source.required"));
          defaultResult = "error";
          return;
        } else {
          // a mapping left without a source, e.g. by the former two-step "Add mapping": back to the overview, where
          // cancel() removes it when it has no fields
          if (mapping.getFields().isEmpty()) {
            addActionMessage(getAlertText("manage.mapping.unfinished.removed",
                StringUtils.defaultString(mapping.getExtension().getTitle())));
          }
          cancel = true;
          validate = false;
          return;
        }
      }
      // set empty filter if not existing
      if (mapping.getFilter() == null) {
        mapping.setFilter(new RecordFilter());
      }
      // determine the core row type
      String coreRowType = resource.getCoreRowType();
      if (coreRowType == null) {
        // not yet set, the current mapping must be the core type
        coreRowType = mapping.getExtension().getRowType();
      }
      LOG.info("Core row type: {}", coreRowType);


      String coreIdTerm = AppConfig.coreIdTerm(coreRowType);
      coreid = extensionManager.get(coreRowType).getProperty(coreIdTerm);
      LOG.info("Field representing the id for the core: {}", coreid);

      // set up the core record id term
      mappingCoreid = mapping.getField(coreid.getQualname());
      if (mappingCoreid == null) {
        mappingCoreid = new PropertyMapping();
        mappingCoreid.setTerm(coreid);
        mappingCoreid.setIndex(mapping.getIdColumn());
        fields = new ArrayList<>(mapping.getExtension().getProperties().size());
      } else {
        fields = new ArrayList<>(mapping.getExtension().getProperties().size() - 1);
      }

      // inspect source
      readSource();

      datasetId = extensionManager.get(mapping.getExtension().getRowType()).getProperty(Constants.DWC_DATASET_ID);

      // prepare all other fields
      for (int i = 0; i < mapping.getExtension().getProperties().size(); i++) {
        ExtensionProperty ep = mapping.getExtension().getProperties().get(i);
        // ignore core id term
        if (!ep.equals(coreid)) {
          PropertyMapping pm = populatePropertyMapping(ep);
          fields.add(pm);

          // also store PropertyMapping by group/class
          String group = StringUtils.trimToEmpty(ep.getGroup());
          fieldsByGroup.computeIfAbsent(group, k -> new ArrayList<>());
          fieldsByGroup.get(group).add(pm);

          // for easy retrieval of PropertyMapping index by qualifiedName...
          fieldsTermIndices.put(ep.getQualname(), fields.lastIndexOf(pm));

          // populate vocabulary terms
          if (ep.getVocabulary() != null) {
            String id = ep.getVocabulary().getUriString();
            vocabTerms.put(id, vocabManager.getI18nVocab(id, getLocaleLanguage(), true));
          }
        }
      }

      // finally, do automapping if no fields are found
      if (mapping.getFields().isEmpty()) {
        automap();
        // only fields count: the link to the core (and the field that mirrors it) is in its own section and usually
        // saved already, so saying so on every visit of a mapping without fields is just noise
        int filled = (int) fields.stream()
          .filter(f -> f.getIndex() != null && f.getIndex() >= 0)
          .filter(f -> mappingCoreid == null || !f.getTerm().equals(mappingCoreid.getTerm()))
          .count();
        if (filled > 0 && sourceChosenNow) {
          // the "Add mapping" dialog posts the source here: save() keeps these fields, and the message goes along
          // with its redirect
          addActionMessage(getAlertText("manage.mapping.automaped", String.valueOf(filled)));
        } else if (filled > 0 && !isHttpPost()) {
          // the page is shown with fields that aren't saved (other POSTs redirect, and the message would go along)
          automappedFields = filled;
          addActionMessage(getAlertText("manage.mapping.automaped.unsaved", String.valueOf(filled)));
        }
      }

      // ensure existing configuration re-loaded
      setDoiUsedForDatasetId(mapping.isDoiUsedForDatasetId());

      if (!isHttpPost()) {
        validateAndReport();
      }
    }
  }

  /**
   * Populate a PropertyMapping from an ExtensionProperty. If the ExtensionProperty is already mapped, preserves
   * the existing PropertyMapping. Otherwise, creates a brand new PropertyMapping.
   *
   * @param ep ExtensionProperty
   * @return PropertyMapping created
   */
  private PropertyMapping populatePropertyMapping(ExtensionProperty ep) {
    // mapped already?
    PropertyMapping pm = mapping.getField(ep.getQualname());
    if (pm == null) {
      // no, create brand new PropertyMapping
      pm = new PropertyMapping();
    }
    pm.setTerm(ep);
    return pm;
  }

  private void readSource() {
    Source src = mapping.getSource();
    if (src == null) {
      columns = new ArrayList<>();
    } else {
      try {
        peek = sourceManager.peek(src, 5);
        // If a user wants to import a source without a header lines, the columns are going to be numbered with the first
        // non-null value as an example. Otherwise, read the file/database normally.
        if ((src.isUrlSource() || src.isFileSource())
            && ((SourceWithHeader) src).getIgnoreHeaderLines() == 0) {
          columns = mapping.getColumns(peek);
        } else {
          columns = sourceManager.columns(src);
        }
        if (columns.isEmpty() && src.getName() != null) {
          addActionWarning(getAlertText("manage.mapping.source.no.columns", src.getName()));
        }
      } catch (Exception e) {
        addActionError(getAlertText("manage.mapping.source.read.failed", src.getName()));
      }
    }
  }

  @Override
  public String save() throws IOException {
    // a new mapping? Adding one goes through here too, before its source is chosen: no "saved" message for that
    boolean isNew = resource.getMapping(id, mid) == null;
    if (isNew) {
      mid = resource.addMapping(mapping);
    }
    // a new mapping added with its source ("Map to…" on the overview) keeps its automapped fields, like one whose
    // source is chosen afterwards; otherwise the mapping page automaps again
    if (!isNew || mapping.getSource() != null) {
      // save field mappings
      Set<PropertyMapping> mappedFields = new TreeSet<>();
      for (PropertyMapping f : fields) {
        int index = f.getIndex() != null ? f.getIndex() : -9999;
        if (index >= 0 || StringUtils.trimToNull(f.getDefaultValue()) != null) {
          mappedFields.add(f);
        }
      }
      // save coreid field (e.g. occurrenceID) so that it is included in mapping, despite being a duplicate of coreid
      // Careful: only save coreid field for core extension mappings, not for extension mapping
      if (resource.getCoreRowType() != null &&
          resource.getCoreRowType().equalsIgnoreCase(mapping.getExtension().getRowType())) {
        mappingCoreid.setIndex(mapping.getIdColumn());
        mappingCoreid.setDefaultValue(mapping.getIdSuffix());
        int index = mappingCoreid.getIndex() != null ? mappingCoreid.getIndex() : -9999;
        if (index >= 0 || StringUtils.trimToNull(mappingCoreid.getDefaultValue()) != null) {
          mappedFields.add(mappingCoreid);
        }
      }
      // back to mapping object
      mapping.setFields(mappedFields);
      // persist other configurations, e.g. using DOI as datasetId
      mapping.setDoiUsedForDatasetId(doiUsedForDatasetId);
    }
    // update last modified dates
    Date lastModified = new Date();
    mapping.setLastModified(lastModified);
    resource.setMappingsModified(lastModified);

    // save entire resource config
    saveResource();
    if (!isNew) {
      addActionMessage(getText("manage.mapping.saved"));
    }
    // report validation without skipping this save
    validateAndReport();
    LOG.debug("mapping saved..");

    // encode id (rowType) before redirect (might be issues with '#' and other characters)
    id = URLEncoder.encode(id, StandardCharsets.UTF_8);

    return "save";
  }

  /**
   * @return true if mapping is a core mapping, false if mapping is an extension mapping
   */
  public boolean isCoreMapping() {
    if (mapping.isCore() && resource.getCoreRowType() != null) {
      return resource.getCoreRowType().equalsIgnoreCase(mapping.getExtension().getRowType());
    }
    return false;
  }

  // by default DefaultWorkflowInterceptor returns "input" on action errors. The result set in prepare() is used
  // instead, e.g. "error" (the overview page) for an unknown extension. The errors can also be ones stored for a
  // redirect, so a request for a mapping that doesn't exist is still a 404, not the mapping page without a mapping.
  @Override
  public String actionErrorOccurred(String currentResultName) {
    if (notFound) {
      return NOT_FOUND;
    }
    // a mapping without a source is never shown: back to the overview, as execute() does
    return cancel ? cancel() : defaultResult;
  }

  /**
   * @return how many fields the page filled in from matching column names on this visit; they aren't saved yet, so the
   * page starts with its "unsaved changes" bar (js/mapping.js)
   */
  public int getAutomappedFields() {
    return automappedFields;
  }

  /**
   * @return the other mappings deleted together with this one: all of them when this is the only core mapping
   * (see Resource.deleteMapping), none otherwise
   */
  public List<ExtensionMapping> getMappingsDeletedWithThis() {
    List<ExtensionMapping> others = new ArrayList<>();
    if (mapping != null && isCoreMapping() && resource.getMappings(resource.getCoreRowType()).size() == 1) {
      for (ExtensionMapping m : resource.getMappings()) {
        if (m != mapping) {
          others.add(m);
        }
      }
    }
    return others;
  }

  public String getIdProblem() {
    return idProblem;
  }

  /**
   * A mapped term the installed core / extension doesn't define, e.g. one removed in a newer version, for the mapping
   * page (#3382). The page doesn't show it as a field, publishing leaves it out and saving the page removes it.
   *
   * @param name the term's name, e.g. materialSampleID
   * @param qualifiedName the term's URI
   * @param column the source column's header, or its number if the source has no such column; null if none
   * @param constant the constant value, null if none
   */
  public record UndefinedTerm(String name, String qualifiedName, String column, String constant) {
    // getters for Freemarker, which doesn't see record accessors
    public String getName() {
      return name;
    }

    public String getQualifiedName() {
      return qualifiedName;
    }

    public String getColumn() {
      return column;
    }

    public String getConstant() {
      return constant;
    }
  }

  /**
   * @return the mapped terms the installed core / extension doesn't define, in column order (#3382)
   */
  public List<UndefinedTerm> getUndefinedTerms() {
    List<UndefinedTerm> undefined = new ArrayList<>();
    if (mapping == null || mapping.getExtension() == null) {
      return undefined;
    }
    for (PropertyMapping f : mapping.getUndefinedFields()) {
      String column = null;
      if (f.getIndex() != null && f.getIndex() >= 0) {
        column = f.getIndex() < columns.size() && columns.get(f.getIndex()) != null
            ? columns.get(f.getIndex()) : String.valueOf(f.getIndex() + 1);
      }
      undefined.add(new UndefinedTerm(ExtensionMapping.termName(f.getTerm()), f.getTerm().qualifiedName(), column,
          StringUtils.trimToNull(f.getDefaultValue())));
    }
    return undefined;
  }

  /**
   * How a core mapping sets the record ID, for the mapping page: an extension shows it next to its link to the core and
   * checks its own suffix against it, a core mapping checks it doesn't repeat the line numbers of another one.
   *
   * @param source the name of the core mapping's source
   * @param mode column, line, uuid or none
   * @param column the name of the ID column, for mode column
   * @param suffix the ID suffix, empty if none
   */
  public record CoreIdSetup(String source, String mode, String column, String suffix) {
    // getters for Freemarker, which doesn't see record accessors
    public String getSource() {
      return source;
    }

    public String getMode() {
      return mode;
    }

    public String getColumn() {
      return column;
    }

    public String getSuffix() {
      return suffix;
    }
  }

  /**
   * @return the ID set-up of the core mappings other than this one
   */
  public List<CoreIdSetup> getCoreIdSetups() {
    List<CoreIdSetup> setups = new ArrayList<>();
    for (ExtensionMapping m : resource.getCoreMappings()) {
      if (m == mapping) {
        continue;
      }
      Integer id = m.getIdColumn();
      String suffix = StringUtils.trimToEmpty(m.getIdSuffix());
      String sourceName = m.getSource() == null ? "" : m.getSource().getName();
      if (id == null || id.equals(ExtensionMapping.NO_ID)) {
        setups.add(new CoreIdSetup(sourceName, "none", null, ""));
      } else if (id.equals(ExtensionMapping.IDGEN_LINE_NUMBER)) {
        setups.add(new CoreIdSetup(sourceName, "line", null, suffix));
      } else if (id.equals(ExtensionMapping.IDGEN_UUID)) {
        setups.add(new CoreIdSetup(sourceName, "uuid", null, ""));
      } else {
        setups.add(new CoreIdSetup(sourceName, "column", columnName(m.getSource(), id), suffix));
      }
    }
    return setups;
  }

  /**
   * @return the name of a source column as the mapping page shows it, "Column #n" for a file without a header line
   */
  private String columnName(Source src, int index) {
    String fallback = "Column #" + (index + 1);
    if (src == null || ((src.isUrlSource() || src.isFileSource()) && ((SourceWithHeader) src).getIgnoreHeaderLines() == 0)) {
      return fallback;
    }
    try {
      List<String> cols = sourceManager.columns(src);
      return index < cols.size() ? cols.get(index) : fallback;
    } catch (Exception e) {
      LOG.debug("Can't read the columns of source {}", src.getName(), e);
      return fallback;
    }
  }

  /**
   * The data types each sample value can't be read as, so the mapping page can flag a value when a column is mapped to
   * a field of that type, also after the column is changed in the page. Checked the same way as the mapping validation.
   *
   * @return per peek row, per column: the names of the data types (integer, decimal, date, uri) the value fails,
   * separated by spaces
   */
  public List<List<String>> getSampleTypeProblems() {
    List<List<String>> problems = new ArrayList<>();
    if (peek == null) {
      return problems;
    }
    DataType[] types = {DataType.integer, DataType.decimal, DataType.date, DataType.uri};
    for (String[] row : peek) {
      List<String> rowProblems = new ArrayList<>();
      if (row != null) {
        for (String val : row) {
          List<String> failed = new ArrayList<>();
          for (DataType type : types) {
            if (!ExtensionMappingValidator.isValidValue(type, val)) {
              failed.add(type.name());
            }
          }
          rowProblems.add(String.join(" ", failed));
        }
      }
      problems.add(rowProblems);
    }
    return problems;
  }

  @StrutsParameter(depth = 2)
  public List<PropertyMapping> getFields() {
    return fields;
  }

  @StrutsParameter(depth = 2)
  public ExtensionMapping getMapping() {
    return mapping;
  }

  @Override
  public boolean acceptableParameterName(String parameterName) {
    return super.acceptableParameterName(parameterName)
        && (!isPropertyOf(parameterName, "mapping") || MAPPING_PARAMETERS.contains(parameterName));
  }
}
