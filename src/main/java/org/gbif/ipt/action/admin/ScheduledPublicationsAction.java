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
package org.gbif.ipt.action.admin;

import org.gbif.ipt.action.POSTAction;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.PublicationAttempt;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.User;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourcePublicationManager;
import org.gbif.ipt.struts2.SimpleTextProvider;

import jakarta.inject.Inject;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.Getter;
import lombok.Setter;

/**
 * Admin-only overview of all resources that have scheduled (auto) publishing enabled.
 * Read-only: no persistence, built in memory from the ResourceManager.
 */
public class ScheduledPublicationsAction extends POSTAction {

  @Serial
  private static final long serialVersionUID = 1L;

  private final ResourceManager resourceManager;
  private final ResourcePublicationManager publicationManager;
  private final VocabulariesManager vocabManager;

  @Getter
  private List<ScheduledPublicationView> scheduledResources = new ArrayList<>();
  @Getter
  private int suspendedCount;

  @Inject
  public ScheduledPublicationsAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager regManager,
      ResourceManager resourceManager,
      ResourcePublicationManager publicationManager,
      VocabulariesManager vocabManager) {
    super(textProvider, cfg, regManager);
    this.resourceManager = resourceManager;
    this.publicationManager = publicationManager;
    this.vocabManager = vocabManager;
  }

  @Override
  public String execute() {
    Map<String, String> frequencies =
        vocabManager.getI18nVocab(Constants.VOCAB_URI_UPDATE_FREQUENCIES, getLocaleLanguage(), false);
    Date now = new Date();
    // as on the manage home page: suspended only means something while auto-publishing is on; otherwise all are paused
    boolean iptAutoPublishing = cfg.isAutoPublishingEnabled();
    String onceLabel = getText("admin.scheduledPublications.once");
    // a make public date is one auto-publication on that date (#3409)
    scheduledResources = resourceManager.list().stream()
        .filter(r -> r.usesAutoPublishing() || r.hasPublicDate())
        .map(r -> withAttempt(r, toView(r, frequencies, onceLabel,
            iptAutoPublishing && r.usesAutoPublishing() && publicationManager.hasMaxProcessFailures(r, false), now)))
        .sorted(Comparator.comparing(ScheduledPublicationView::getNextPublished,
            Comparator.nullsLast(Comparator.naturalOrder())))
        .toList();
    suspendedCount = (int) scheduledResources.stream().filter(ScheduledPublicationView::isSuspended).count();
    return SUCCESS;
  }

  /**
   * Adds whether the resource is publishing now and how its last attempt ended.
   */
  private ScheduledPublicationView withAttempt(Resource r, ScheduledPublicationView v) {
    v.setPublishing(publicationManager.isLocked(r.getShortname()));
    PublicationAttempt attempt = publicationManager.getLastAttempt(r.getShortname());
    // an attempt from before the resource was created was a deleted resource's with the same shortname
    if (attempt != null && (r.getCreated() == null || !attempt.getDate().before(r.getCreated()))) {
      v.setAttemptOutcome(attempt.getOutcome().name());
      v.setAttemptDate(attempt.getDate());
      v.setAttemptReason(attempt.getReason());
    }
    return v;
  }

  public boolean isAutoPublishingEnabled() {
    return cfg.isAutoPublishingEnabled();
  }

  public boolean isAutoPublishingAdminOnly() {
    return cfg.isAutoPublishingAdminOnly();
  }

  /**
   * @param onceLabel the frequency shown for a make public date: alone, or after the schedule's
   * @param suspended the schedule stopped after too many failures; a make public date still runs
   */
  static ScheduledPublicationView toView(Resource r, Map<String, String> frequencies, String onceLabel,
                                         boolean suspended, Date now) {
    ScheduledPublicationView v = new ScheduledPublicationView();
    v.setShortname(r.getShortname());
    v.setTitle(r.getTitle());
    v.setManagers(managerNames(r));
    List<String> labels = new ArrayList<>();
    Date next = null;
    if (r.usesAutoPublishing() && r.getUpdateFrequency() != null) {
      String id = r.getUpdateFrequency().getIdentifier();
      labels.add(frequencies.getOrDefault(id, id));
      next = suspended ? null : r.getNextPublished();
    }
    if (r.hasPublicDate()) {
      labels.add(onceLabel);
      if (next == null || r.getMakePublicDate().before(next)) {
        next = r.getMakePublicDate();
      }
    }
    v.setFrequency(String.join(" + ", labels));
    v.setLastPublished(r.getLastPublished());
    v.setNextPublished(next == null ? r.getNextPublished() : next);
    v.setRecordsPublished(r.getRecordsPublished());
    v.setSuspended(suspended && !r.hasPublicDate());
    // a next date in the past means the scheduled run didn't happen (or hasn't finished yet)
    v.setOverdue(!v.isSuspended() && v.getNextPublished() != null && v.getNextPublished().before(now));
    return v;
  }

  private static String managerNames(Resource r) {
    List<String> names = new ArrayList<>();
    User creator = r.getCreator();
    if (creator != null) {
      names.add(creator.getName());
    }
    Set<User> managers = r.getManagers();
    if (managers != null) {
      for (User m : managers) {
        if (m != null && !names.contains(m.getName())) {
          names.add(m.getName());
        }
      }
    }
    return String.join(", ", names);
  }

  /** Flat, read-only view object for the template. */
  @Getter
  @Setter
  public static class ScheduledPublicationView {
    private String shortname;
    private String title;
    private String managers;
    /** The frequency's label in the page language, e.g. "Monthly". */
    private String frequency;
    private Date lastPublished;
    private Date nextPublished;
    private long recordsPublished;
    /** Stopped after too many failed attempts in a row; publishing by hand resumes it. */
    private boolean suspended;
    private boolean overdue;
    /** Being published right now. */
    private boolean publishing;
    /** How the last attempt since the IPT started ended (a PublicationAttempt.Outcome), null if there was none. */
    private String attemptOutcome;
    private Date attemptDate;
    /** Why the last attempt failed. */
    private String attemptReason;
  }
}
