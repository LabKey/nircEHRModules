/*
 * Copyright (c) 2024-2026 LabKey Corporation
 *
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

package org.labkey.test.tests.nirc_ehr;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.labkey.api.reader.Readers;
import org.labkey.api.util.FileUtil;
import org.labkey.remoteapi.CommandException;
import org.labkey.remoteapi.Connection;
import org.labkey.remoteapi.SimplePostCommand;
import org.labkey.remoteapi.core.SaveModulePropertiesCommand;
import org.labkey.remoteapi.query.ContainerFilter;
import org.labkey.remoteapi.query.Filter;
import org.labkey.remoteapi.query.SelectRowsCommand;
import org.labkey.remoteapi.query.ImportDataCommand;
import org.labkey.remoteapi.query.InsertRowsCommand;
import org.labkey.remoteapi.query.RowsResponse;
import org.labkey.remoteapi.security.CreateUserResponse;
import org.labkey.test.Locator;
import org.labkey.test.TestFileUtils;
import org.labkey.test.WebTestHelper;
import org.labkey.test.categories.EHR;
import org.labkey.test.components.CustomizeView;
import org.labkey.test.components.dumbster.EmailRecordTable;
import org.labkey.test.components.ext4.Window;
import org.labkey.test.components.ui.grids.QueryGrid;
import org.labkey.test.pages.ehr.AnimalHistoryPage;
import org.labkey.test.pages.ehr.EHRAdminPage;
import org.labkey.test.pages.ehr.EHRLookupPage;
import org.labkey.test.pages.ehr.EnterDataPage;
import org.labkey.test.pages.ehr.NotificationAdminPage;
import org.labkey.test.pages.ehr.ParticipantViewPage;
import org.labkey.test.params.ModuleProperty;
import org.labkey.test.tests.ehr.AbstractGenericEHRTest;
import org.labkey.test.util.DataRegionTable;
import org.labkey.test.util.Ext4Helper;
import org.labkey.test.util.LogMethod;
import org.labkey.test.util.PortalHelper;
import org.labkey.test.util.PostgresOnlyTest;
import org.labkey.test.util.ehr.EHRClientAPIHelper;
import org.labkey.test.util.ext4cmp.Ext4ComboRef;
import org.labkey.test.util.ext4cmp.Ext4FieldRef;
import org.labkey.test.util.ext4cmp.Ext4GridRef;
import org.openqa.selenium.Keys;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.labkey.test.components.html.Input.Input;

@Category({EHR.class})
public class NIRC_EHRTest extends AbstractGenericEHRTest implements PostgresOnlyTest
{
    private static final String PROJECT_NAME = "NIRC";
    private static final String PROJECT_TYPE = "NIRC EHR";
    private static final String DATA_VALIDATION_NOTIFICATION = "org.labkey.nirc_ehr.notification.NIRCDataValidationNotification";
    private static final String DATA_VALIDATION_SUBJECT = "Data Validation Notification";
    private static final String DATA_VALIDATION_SPECIES = "Rhesus Macaque";
    private static final String DATA_VALIDATION_SPECIES_CODE = "10"; // ehr_lookups.species_codes code for DATA_VALIDATION_SPECIES
    private static final File orchardFileLocation = TestFileUtils.getTestTempDir();
    private static final String NIRC_BASIC_SUBMITTER = "ac_bs@nirctest.com";
    private static final String NIRC_BASIC_SUBMITTER_NAME = "ac bs";
    private static final String NIRC_BASIC_SUBMITTER_VET_TECH = "vet_tech_bs@nirctest.com";
    private static final String NIRC_FULL_SUBMITTER_VET_TECH = "vet_tech_fs@nirctest.com";
    private static final String NIRC_FULL_SUBMITTER_VET = "vet_fs@nirctest.com";
    private static final String NIRC_VET_NAME = "vet fs";
    private static final String NIRC_INACTIVE_PERFORMER = "inactive_performer@nirctest.com";

    private static final String deadAnimalId = "D5454";
    private static final String departedAnimalId = "H6767";
    private static final String aliveAnimalId = "A4545";
    // Dedicated animal for testScheduledObservationTaskGrouping; provisioned (alive, housed, assigned) in
    // createTestSubjects so the clinical case form raises no warnings that would keep the validation banner up.
    private static final String taskGroupAnimalId = "TESTGRP9090";
    // Dedicated animal for testObservationTypeDerivedFromCategory; provisioned the same way so the Observations
    // form can be submitted final in one step.
    private static final String obsTypeAnimalId = "TESTOBSTYPE9191";
    // Dedicated pair for testScheduledObservationStaysWithItsAnimal; both get their observation order from the
    // same entry form, so the two orders share a taskid. Provisioned the same way as the animals above.
    private static final String sharedOrderAnimalId = "TESTSHARED8181";
    private static final String sharedOrderOtherAnimalId = "TESTSHARED8282";
    // Dedicated animal for testDailyObsOrdersNotDuplicatedOnCaseUpdate.
    private static final String dailyOrderAnimalId = "TESTDAILY8383";
    // Dedicated animal for testScheduledObservationsNotDuplicatedOnResave.
    private static final String resaveAnimalId = "TESTRESAVE8484";
    // Dedicated animal for testScheduledObservationGroupDeletedWithItsEntry.
    private static final String groupDeleteAnimalId = "TESTGROUPDEL8585";
    // Dedicated animal for testScheduledObservationGroupEditSurvivesSharedTask.
    private static final String sharedTaskGroupAnimalId = "TESTSHAREDGRP8686";
    // Dedicated animal for testCopyTaskFinalizeLeavesFormTaskWithDrafts.
    private static final String copyTaskDraftAnimalId = "TESTCOPYDRAFT8787";
    // Dedicated animals for the review-required case tests.
    private static final String caseLinkAnimalId = "TESTCASELINK8888";
    private static final String caseGuardAnimalId = "TESTCASEGUARD8989";
    private static final String caseCloseAnimalId = "TESTCASECLOSE9292";
    private static final String caseRoundsAnimalId = "TESTCASEROUNDS9393";
    private static final String caseRoundTripAnimalId = "TESTCASETRIP9494";
    private static final String performedByAnimalId = "TESTPERFBY9595";

    private final String[] weightFields = {"Id", "date", "enddate", "project", "weight", FIELD_QCSTATELABEL, FIELD_OBJECTID, FIELD_LSID, "_recordid", "performedby"};
    private final Object[] weightData1 = {getExpectedAnimalIDCasing("TESTSUBJECT1"), EHRClientAPIHelper.DATE_SUBSTITUTION, null, null, "12", EHRQCState.IN_PROGRESS.label, null, null, "_recordID", 1004};

    DateTimeFormatter _dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @BeforeClass
    public static void setupProject() throws Exception
    {
        NIRC_EHRTest init = getCurrentTest();
        init.doSetup();
    }

    @Override
    public void importStudy()
    {
        File path = FileUtil.appendPath(TestFileUtils.getLabKeyRoot(), org.labkey.api.util.Path.parse(getModulePath() + "/resources/referenceStudy"));
        importFolderByPath(path, getContainerPath(), 1);
        path = TestFileUtils.getSampleData("nirc_ehr/study");
        importFolderByPath(path, getContainerPath(), 2);
    }

    @Override
    protected String getExpectedAnimalIDCasing(String id)
    {
        return id.toUpperCase();
    }

    @Override
    @LogMethod
    protected void populateProtocolRecords() throws Exception
    {
        final String emailDomain = "@ehrstudy.test";
        CreateUserResponse inves1 = _userHelper.createUser(INVES_ID + emailDomain, true);
        CreateUserResponse inves2 = _userHelper.createUser(DUMMY_INVES + emailDomain, true);
        goToEHRFolder();
        _permissionsHelper.addUserToProjGroup(inves1.getEmail(), getProjectName(), INVESTIGATOR.getGroup());
        _permissionsHelper.addUserToProjGroup(inves2.getEmail(), getProjectName(), INVESTIGATOR.getGroup());

        InsertRowsCommand insertCmd = new InsertRowsCommand("ehr", "protocol");

        Map<String, Object> rowMap = new HashMap<>();
        rowMap.put("protocol", PROTOCOL_ID);
        rowMap.put("InvestigatorId", inves1.getUserId());
        rowMap.put("title", PROTOCOL_ID);
        insertCmd.addRow(rowMap);
        rowMap = new HashMap<>();
        rowMap.put("protocol", DUMMY_PROTOCOL);
        rowMap.put("InvestigatorId", inves2.getUserId());
        rowMap.put("title", DUMMY_PROTOCOL);
        insertCmd.addRow(rowMap);

        insertCmd.execute(createDefaultConnection(), getContainerPath());
    }

    public void importFolderByPath(File path, String containerPath, int finishedJobsExpected)
    {
        setPipelineRoot(path.getPath(), false);

        beginAt(WebTestHelper.getBaseURL() + "/" + containerPath + "/pipeline-status-begin.view");
        clickButton("Process and Import Data", defaultWaitForPage);
        _fileBrowserHelper.expandFileBrowserRootNode();
        _fileBrowserHelper.checkFileBrowserFileCheckbox("folder.xml");
        _fileBrowserHelper.selectImportDataAction("Import Folder");

        Locator cb = Locator.checkboxByName("validateQueries");
        waitForElement(cb);
        uncheckCheckbox(cb);
        clickButton("Start Import");

        waitForPipelineJobsToComplete(finishedJobsExpected, "Folder import", false, MAX_WAIT_SECONDS * 2500);
    }

    @Override
    protected String getModuleDirectory()
    {
        return "nircEHRModules/nirc_ehr";
    }

    @Override
    protected boolean doSetUserPasswords()
    {
        return true;
    }

    @Override
    public String getModulePath()
    {
        return "/server/modules/" + getModuleDirectory();
    }

    @Override
    protected File getStudyPolicyXML()
    {
        return TestFileUtils.getSampleData("nircEHRStudyPolicy.xml");
    }

    @Override
    @LogMethod
    protected void populateInitialData() throws Exception
    {
        FileUtils.deleteQuietly(orchardFileLocation);
        FileUtils.forceMkdir(orchardFileLocation);
        List<ModuleProperty> props = List.of(
                new ModuleProperty("EHR", "/" + getProjectName(), "EHRCustomModule", "NIRC_EHR"),
                new ModuleProperty("NIRC_EHR", "/", "NIRCOrchardFileLocation", orchardFileLocation.getAbsolutePath())
        );
        SaveModulePropertiesCommand command = new SaveModulePropertiesCommand(props);
        command.execute(createDefaultConnection(), "/");

        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "populateLookupData", Map.of("manifest", "lookupsManifestTest")));

        waitForElement(Locator.linkWithText("Populate Lookups"));
        click(Locator.linkWithText("Populate Lookups"));
        acceptAlert();

        waitFor(() -> Input(Locator.textarea("populateLookupResults"), getDriver()).waitFor().getValue().contains("Loading lookups is complete."),
                "Lookups didn't finish loading", 60000);

        waitForElement(Locator.linkWithText("Populate Reports"));
        click(Locator.linkWithText("Populate Reports"));
        acceptAlert();

        waitFor(() -> Input(Locator.textarea("populateLookupResults"), getDriver()).waitFor().getValue().contains("Loading reports is complete."),
                "Reports didn't finish loading", 60000);
        populateFormulary();
    }

    private void populateFormulary() throws IOException, CommandException
    {
        InsertRowsCommand insertRowsCommand = new InsertRowsCommand("ehr_lookups", "drug_defaults");
        insertRowsCommand.addRow(new HashMap<>()
        {
            {
                put("code", "NIRC-001");
            }
        });

        RowsResponse saveRowsResponse = insertRowsCommand.execute(getApiHelper().getConnection(), getContainerPath());
    }

    @Override
    protected void populateRoomRecords() throws Exception
    {
        InsertRowsCommand insertCmd = new InsertRowsCommand("ehr_lookups", "rooms");
        Map<String, Object> rowMap = new HashMap<>();
        rowMap.put("name", ROOM_ID);
        rowMap.put("floor", "floor1");
        rowMap.put("housingType", 1);
        rowMap.put("housingCondition", 1);
        insertCmd.addRow(rowMap);

        rowMap = new HashMap<>();
        rowMap.put("name", ROOM_ID2);
        rowMap.put("floor", "floor2");
        rowMap.put("housingType", 1);
        rowMap.put("housingCondition", 1);
        insertCmd.addRow(rowMap);

        insertCmd.execute(createDefaultConnection(), getContainerPath());
    }

    private void doSetup() throws Exception
    {
        initProject(PROJECT_TYPE);
        goToEHRFolder();
        createTestSubjects();
        addNIRCEhrLinks();
        addExtensibleCols();
        enableSiteNotification();
        populateLocations();
        addUsersAndPermissions();//create users and assign roles, created for Death/Necropsy form, but users can be repurposed for other forms.
        populateEHRTables();
    }

    @LogMethod
    private void populateEHRTables()
    {
        goToEHRFolder();
        File fileName = FileUtil.appendPath(TestFileUtils.getLabKeyRoot(), org.labkey.api.util.Path.parse(getModulePath() + "/resources/data/observation_types.tsv"));
        ImportDataCommand command = new ImportDataCommand("ehr", "observation_types");
        command.setFile(fileName);
        try
        {
            command.execute(getApiHelper().getConnection(), getContainerPath());
        }
        catch (IOException | CommandException e)
        {
            log("Error while inserting into observation_types " + e.getMessage());
        }

    }

    private void enableSiteNotification()
    {
        log("Enabling the notification at the site level");
        goToAdminConsole().clickNotificationServiceAdmin();
        _ext4Helper.selectComboBoxItem("Status of Notification Service:", "Enabled");
        clickButton("Save", 0);
        _helper.clickExt4WindowBtn("Success", "OK");
    }

    private void enableNotification(String notificationClass)
    {
        goToEHRFolder();
        _containerHelper.enableModule("Dumbster");
        log("Setup the notification service for this container");
        EHRAdminPage.beginAt(this, getContainerPath());
        NotificationAdminPage notificationAdminPage = EHRAdminPage.clickNotificationService(this);
        notificationAdminPage.setNotificationUserAndReplyEmail(DATA_ADMIN_USER);
        notificationAdminPage.addManageUsers(notificationClass, "EHR Administrators");
        notificationAdminPage.enableRequestAdminAlerts("status_" + notificationClass);
    }

    @LogMethod
    private void populateLocations() throws IOException, CommandException
    {
        goToEHRFolder();
        log("Inserting values in rooms");
        InsertRowsCommand roomCmd = new InsertRowsCommand("ehr_lookups", "rooms");
        roomCmd.addRow(Map.of("name", "R1", "floor", "F1"));
        roomCmd.addRow(Map.of("name", "R2", "floor", "F2"));
        roomCmd.addRow(Map.of("name", "R3", "floor", "F3"));
        roomCmd.execute(getApiHelper().getConnection(), getContainerPath());

        log("Inserting values in cage");
        InsertRowsCommand cageCmd = new InsertRowsCommand("ehr_lookups", "cage");
        cageCmd.addRow(Map.of("location", "L1", "cage", "C1", "room", "R1"));
        cageCmd.addRow(Map.of("location", "L2", "cage", "C2", "room", "R1"));
        cageCmd.addRow(Map.of("location", "L3", "cage", "C3", "room", "R2"));
        cageCmd.addRow(Map.of("location", "L4", "cage", "C4", "room", "R3"));
        cageCmd.execute(getApiHelper().getConnection(), getContainerPath());
    }

    private void addExtensibleCols()
    {
        log("Setup the EHR table definitions");
        EHRAdminPage.beginAt(this, getContainerPath());
        clickAndWait(Locator.linkWithText("EHR Extensible Columns"));

        log("Load EHR table definitions");
        click(Locator.linkWithText("Load EHR table definitions"));
        waitForElement(Locator.tagWithClass("span", "x4-window-header-text").withText("Success"));
        assertExt4MsgBox("EHR tables updated successfully.", "OK");

        log("Load EHR_Lookup table definitions");
        Locator.linkWithText("Load EHR_Lookup table definitions").findElement(getDriver()).click();
        waitForElement(Ext4Helper.Locators.window().withDescendant(Window.Locators.title().withText("Success")));
        assertExt4MsgBox("EHR_Lookups tables updated successfully.", "OK");
    }

    private void addNIRCEhrLinks()
    {
        navigateToFolder(getProjectName(), getFolderName());
        (new PortalHelper(this)).addWebPart("NIRC EHR Links");
    }

    @Override
    protected String getMale()
    {
        return "3";
    }

    @Override
    protected String getFemale()
    {
        return "2";
    }

    @Test
    public void testSetup()
    {

    }

    @Override
    protected String getProjectName()
    {
        return PROJECT_NAME;
    }

    @Override
    protected String getAnimalHistoryPath()
    {
        return "/ehr/" + PROJECT_NAME + "/animalHistory.view?";
    }

    @Override
    protected List<String> skipLinksForValidation()
    {
        List<String> links = new ArrayList<>(super.skipLinksForValidation());
        links.add("ehr-colonyOverview.view"); // Not fully implemented
        return links;
    }

    @Override
    protected void createTestSubjects() throws Exception
    {
        String[] fields;
        Object[][] data;
        SimplePostCommand insertCommand;

        //insert into demographics
        log("Creating test subjects");
        fields = new String[]{"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid", "performedby"};
        data = new Object[][]{
                {SUBJECTS[0], "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004},
                {SUBJECTS[1], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004},
                {SUBJECTS[2], "Marmoset", (new Date()).toString(), getFemale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004},
                {SUBJECTS[3], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004},
                {SUBJECTS[4], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "demographics", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", StringUtils.join(SUBJECTS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //for simplicity, also create the animals from MORE_ANIMAL_IDS right now
        data = new Object[][]{
                {MORE_ANIMAL_IDS[0], "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004},
                {MORE_ANIMAL_IDS[1], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004},
                {MORE_ANIMAL_IDS[2], "Marmoset", (new Date()).toString(), getFemale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004},
                {MORE_ANIMAL_IDS[3], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004},
                {MORE_ANIMAL_IDS[4], "Cynomolgus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "demographics", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", StringUtils.join(MORE_ANIMAL_IDS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //used as initial dates
        Date pastDate1 = TIME_FORMAT.parse("2012-01-03 09:30");
        Date pastDate2 = TIME_FORMAT.parse("2012-05-03 19:20");

        //set housing
        log("Creating initial housing records");
        fields = new String[]{"Id", "date", "enddate", "room", "cage", "performedby"};
        data = new Object[][]{
                {SUBJECTS[0], pastDate1, pastDate2, getRooms()[0], CAGES[0], 1004},
                {SUBJECTS[0], pastDate2, null, getRooms()[0], CAGES[0], 1004},
                {SUBJECTS[1], pastDate1, pastDate2, getRooms()[0], CAGES[0], 1004},
                {SUBJECTS[1], pastDate2, null, getRooms()[2], CAGES[2], 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Housing", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Housing", new Filter("Id", StringUtils.join(SUBJECTS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //set a base weight
        log("Setting initial weights");
        fields = new String[]{"Id", "date", "weight", "QCStateLabel", "performedby"};
        data = new Object[][]{
                {SUBJECTS[0], pastDate2, 10.5, EHRQCState.COMPLETED.label, 1004},
                {SUBJECTS[0], new Date(), 12, EHRQCState.COMPLETED.label, 1004},
                {SUBJECTS[1], new Date(), 12, EHRQCState.COMPLETED.label, 1004},
                {SUBJECTS[2], new Date(), 12, EHRQCState.COMPLETED.label, 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Weight", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Weight", new Filter("Id", StringUtils.join(SUBJECTS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //set assignment
        log("Setting initial assignments");
        fields = new String[]{"Id", "date", "enddate", "project", "performedby"};
        data = new Object[][]{
                {SUBJECTS[0], pastDate1, pastDate2, PROJECTS[0], 1004},
                {SUBJECTS[1], pastDate1, pastDate2, PROJECTS[0], 1004},
                {SUBJECTS[1], pastDate2, null, PROJECTS[2], 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Assignment", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Assignment", new Filter("Id", StringUtils.join(SUBJECTS, ";"), Filter.Operator.IN));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        // Fully provision the task-grouping test animal (alive demographics, current housing, active assignment) so
        // the clinical case form has no unknown-animal warnings to keep the validation banner from clearing.
        log("Creating task grouping test subject");
        fields = new String[]{"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid", "performedby"};
        data = new Object[][]{
                {taskGroupAnimalId, "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "demographics", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", taskGroupAnimalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        fields = new String[]{"Id", "date", "enddate", "room", "cage", "performedby"};
        data = new Object[][]{
                {taskGroupAnimalId, pastDate1, null, getRooms()[0], CAGES[0], 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Housing", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Housing", new Filter("Id", taskGroupAnimalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        fields = new String[]{"Id", "date", "enddate", "project", "performedby"};
        data = new Object[][]{
                {taskGroupAnimalId, pastDate1, null, PROJECTS[0], 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Assignment", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Assignment", new Filter("Id", taskGroupAnimalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        // Fully provision the observation-type test animal for the same reason.
        log("Creating observation type test subject");
        fields = new String[]{"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid", "performedby"};
        data = new Object[][]{
                {obsTypeAnimalId, "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "demographics", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", obsTypeAnimalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        fields = new String[]{"Id", "date", "enddate", "room", "cage", "performedby"};
        data = new Object[][]{
                {obsTypeAnimalId, pastDate1, null, getRooms()[0], CAGES[1], 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Housing", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Housing", new Filter("Id", obsTypeAnimalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        fields = new String[]{"Id", "date", "enddate", "project", "performedby"};
        data = new Object[][]{
                {obsTypeAnimalId, pastDate1, null, PROJECTS[0], 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Assignment", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Assignment", new Filter("Id", obsTypeAnimalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        provisionTestSubject(sharedOrderAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(sharedOrderOtherAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(dailyOrderAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(resaveAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(groupDeleteAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(sharedTaskGroupAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(copyTaskDraftAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(caseLinkAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(caseGuardAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(caseCloseAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(caseRoundsAnimalId, CAGES[2], pastDate1);
        provisionTestSubject(caseRoundTripAnimalId, CAGES[2], pastDate1);

        primeCaches();
    }

    // Fully provisions an animal (alive demographics, current housing, active assignment) so the clinical data
    // entry forms raise no unknown-animal warnings that would keep the validation banner up.
    private void provisionTestSubject(String animalId, String cage, Date housedSince) throws Exception
    {
        log("Creating test subject " + animalId);
        String[] fields = new String[]{"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid", "performedby"};
        Object[][] data = new Object[][]{
                {animalId, "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004}
        };
        SimplePostCommand insertCommand = getApiHelper().prepareInsertCommand("study", "demographics", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", animalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        fields = new String[]{"Id", "date", "enddate", "room", "cage", "performedby"};
        data = new Object[][]{
                {animalId, housedSince, null, getRooms()[0], cage, 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Housing", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Housing", new Filter("Id", animalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        fields = new String[]{"Id", "date", "enddate", "project", "performedby"};
        data = new Object[][]{
                {animalId, housedSince, null, PROJECTS[0], 1004}
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Assignment", "lsid", fields, data);
        getApiHelper().deleteAllRecords("study", "Assignment", new Filter("Id", animalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());
    }

    @Override
    protected String[] getWeightFields()
    {
        return weightFields;
    }

    @Override
    protected Object[] getWeightData1()
    {
        return weightData1;
    }

    @Test
    public void testWeightValidation()
    {
        //initialize weight of subject 3
        String[] fields;
        Object[][] data;
        SimplePostCommand insertCommand;
        fields = new String[]{"Id", "date", "weight", "QCStateLabel", "performedby"};
        data = new Object[][]{
                {SUBJECTS[3], new Date(), 12, EHRQCState.COMPLETED.label, 1004},
        };
        insertCommand = getApiHelper().prepareInsertCommand("study", "Weight", "lsid", fields, data);
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());

        //expect weight out of range
        data = new Object[][]{
                {SUBJECTS[3], new Date(), null, null, 120, EHRQCState.IN_PROGRESS.label, null, null, "recordID", 1004}
        };
        Map<String, List<String>> expected = new HashMap<>();
        expected.put("weight", Arrays.asList(
                "WARN: Weight above the allowable value of 20.0 kg for Cynomolgus",
                "INFO: Weight gain of >10%. Last weight 12 kg")
        );
        getApiHelper().testValidationMessage(DATA_ADMIN.getEmail(), "study", "weight", getWeightFields(), data, expected);

        //expect INFO for +10% diff
        data = new Object[][]{
                {SUBJECTS[3], new Date(), null, null, 20, EHRQCState.IN_PROGRESS.label, null, null, "recordID", 1004}
        };
        expected = new HashMap<>();
        expected.put("weight", Collections.singletonList("INFO: Weight gain of >10%. Last weight 12 kg"));
        getApiHelper().testValidationMessage(DATA_ADMIN.getEmail(), "study", "weight", getWeightFields(), data, expected);

        //expect INFO for -10% diff
        data = new Object[][]{
                {SUBJECTS[3], new Date(), null, null, 5, EHRQCState.IN_PROGRESS.label, null, null, "recordID", 1004}
        };
        expected = new HashMap<>();
        expected.put("weight", Collections.singletonList("INFO: Weight drop of >10%. Last weight 12 kg"));
        getApiHelper().testValidationMessage(DATA_ADMIN.getEmail(), "study", "weight", getWeightFields(), data, expected);

        //TODO: test error threshold
    }

    @Test
    public void testArrivalForm()
    {
        String arrivedAnimal = "30905";
        LocalDateTime now = LocalDateTime.now();

        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Arrivals"));
        lockForm();

        Ext4GridRef arrivals = _helper.getExt4GridForFormSection("Arrivals");
        _helper.addRecordToGrid(arrivals);
        arrivals.setGridCellJS(1, "date", now.minusDays(1).format(DateTimeFormatter.ofPattern(DATE_TIME_FORMAT_STRING)));
        arrivals.setGridCell(1, "arrivalType", "Non-quarantine Arrival");
        arrivals.setGridCell(1, "acquisitionType", "Lab Transfer (Wild Born)");
        arrivals.setGridCell(1, "Id", arrivedAnimal);
        arrivals.setGridCell(1, "cage", "C1");
        arrivals.setGridCell(1, "project", "640991");
        arrivals.setGridCell(1, "arrivalProtocol", "dummyprotocol");
        arrivals.setGridCell(1, "Id/demographics/gender", "female");
        arrivals.setGridCell(1, "Id/demographics/geographic_origin", "BRAZIL");
        arrivals.setGridCell(1, "Id/demographics/species", "Macaca nemestrina PIG");
        arrivals.setGridCellJS(1, "Id/demographics/birth", now.minusDays(7).format(DateTimeFormatter.ofPattern(DATE_TIME_FORMAT_STRING)));
        arrivals.setGridCell(1, "sourceFacility", "BIOQUAL, Inc.");
        submitForm("Submit Final", "Finalize");

        goToSchemaBrowser();
        DataRegionTable table = viewQueryData("study", "arrival");
        table.setFilter("Id", "Equals", arrivedAnimal);
        CustomizeView view = table.openCustomizeGrid();
        view.addColumn("cage");
        view.addColumn("project");
        view.addColumn("arrivalProtocol");
        view.applyCustomView();
        Assert.assertEquals("Invalid Arrival record", Arrays.asList(arrivedAnimal), table.getRowDataAsText(0, "Id"));
        Assert.assertEquals("Invalid Arrival record", Arrays.asList("C1"), table.getRowDataAsText(0, "cage"));
        Assert.assertEquals("Invalid Arrival record", Arrays.asList("640991"), table.getRowDataAsText(0, "project"));
        Assert.assertEquals("Invalid Arrival record", Arrays.asList("dummyprotocol"), table.getRowDataAsText(0, "arrivalProtocol"));

        verifyRowCreated("study", "birth", arrivedAnimal, 1);
        verifyRowCreated("study", "assignment", arrivedAnimal, 1);
        verifyRowCreated("study", "protocolAssignment", arrivedAnimal, 1);
        verifyRowCreated("study", "demographics", arrivedAnimal, 1);
        verifyRowCreated("study", "housing", arrivedAnimal, 1);

        log("Verifying Orchard file is created");
        verifyOrchardFileGenerated(arrivedAnimal);
    }

    @Test
    public void testRearrivalForm() throws Exception
    {
        String rearrivedAnimal = getExpectedAnimalIDCasing("R7373");
        LocalDateTime now = LocalDateTime.now();

        goToEHRFolder();

        log("Seeding an animal that has left the center");
        for (String query : List.of("arrival", "departure", "assignment", "protocolAssignment", "housing", "demographics"))
            getApiHelper().deleteAllRecords("study", query, new Filter("Id", rearrivedAnimal));

        // The departed status is seeded straight onto demographics because a departure does not recalculate
        // calculated_status in this module, so inserting one alone would leave the animal alive.
        String[] demographicsFields = {"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid", "performedby"};
        Object[][] demographicsData = {{rearrivedAnimal, "Rhesus", now.minusDays(30).toString(), getMale(), new Date(), "Shipped", UUID.randomUUID().toString(), 1004}};
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "demographics", "lsid", demographicsFields, demographicsData), getExtraContext());

        InsertRowsCommand departure = new InsertRowsCommand("study", "departure");
        departure.addRow(Map.of("Id", rearrivedAnimal, "date", now.minusDays(2), "destination", "Oregon NPRC", "performedby", 1004));
        departure.execute(getApiHelper().getConnection(), getContainerPath());

        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Rearrivals"));
        lockForm();

        Ext4GridRef rearrivals = _helper.getExt4GridForFormSection("Rearrivals");
        _helper.addRecordToGrid(rearrivals);

        log("A rearrival collects project, protocol and location, and does not collect acquisition type or CITES");
        Assert.assertTrue("Project should be on the Rearrival form", rearrivals.isColumnPresent("project", true));
        Assert.assertTrue("Protocol should be on the Rearrival form", rearrivals.isColumnPresent("arrivalProtocol", true));
        Assert.assertTrue("Location should be on the Rearrival form", rearrivals.isColumnPresent("cage", true));
        Assert.assertFalse("Acquisition type should not be on the Rearrival form", rearrivals.isColumnPresent("acquisitionType", true));
        Assert.assertFalse("CITES should not be on the Rearrival form", rearrivals.isColumnPresent("CITES", true));

        rearrivals.setGridCellJS(1, "date", now.minusDays(1).format(DateTimeFormatter.ofPattern(DATE_TIME_FORMAT_STRING)));
        rearrivals.setGridCell(1, "arrivalType", "Non-quarantine Arrival");
        rearrivals.setGridCell(1, "Id", rearrivedAnimal);
        rearrivals.setGridCell(1, "cage", "C1");
        rearrivals.setGridCell(1, "project", "640991");
        rearrivals.setGridCell(1, "arrivalProtocol", "dummyprotocol");
        rearrivals.setGridCell(1, "sourceFacility", "BIOQUAL, Inc.");
        submitForm("Submit Final", "Finalize");

        goToSchemaBrowser();
        DataRegionTable table = viewQueryData("study", "arrival");
        table.setFilter("Id", "Equals", rearrivedAnimal);
        CustomizeView view = table.openCustomizeGrid();
        view.addColumn("cage");
        view.addColumn("project");
        view.addColumn("arrivalProtocol");
        view.applyCustomView();
        Assert.assertEquals("Invalid Rearrival record", Arrays.asList("C1"), table.getRowDataAsText(0, "cage"));
        Assert.assertEquals("Invalid Rearrival record", Arrays.asList("640991"), table.getRowDataAsText(0, "project"));
        Assert.assertEquals("Invalid Rearrival record", Arrays.asList("dummyprotocol"), table.getRowDataAsText(0, "arrivalProtocol"));

        log("The rearrival opens the assignment, protocol assignment and housing records that the departure closed");
        verifyRowCreated("study", "assignment", rearrivedAnimal, 1);
        verifyRowCreated("study", "protocolAssignment", rearrivedAnimal, 1);
        verifyRowCreated("study", "housing", rearrivedAnimal, 1);

        log("The rearrived animal is alive again");
        List<Map<String, Object>> rows = executeSelectRowCommand("study", "demographics", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("Id", rearrivedAnimal))).getRows();
        assertEquals("Expected one demographics record for the rearrived animal", 1, rows.size());
        assertEquals("Rearrived animal should be alive", "Alive", rows.getFirst().get("calculated_status"));
    }

    @Test
    public void testBirthForm()
    {
        String bornAnimal = "80801";
        LocalDateTime now = LocalDateTime.now();

        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Birth"));
        lockForm();

        Ext4GridRef births = _helper.getExt4GridForFormSection("Births");
        _helper.addRecordToGrid(births);
        births.setGridCellJS(1, "date", now.minusDays(1).format(DateTimeFormatter.ofPattern(DATE_TIME_FORMAT_STRING)));
        births.setGridCell(1, "Id", bornAnimal);
        births.setGridCell(1, "cage", "C3");
        births.setGridCell(1, "Id/demographics/species", "Cebus apella CAP");
        births.setGridCell(1, "Id/demographics/gender", "female");
        births.setGridCell(1, "project", "795644");
        births.setGridCell(1, "birthProtocol", "protocol101");
        submitForm("Submit Final", "Finalize");

        goToSchemaBrowser();
        DataRegionTable table = viewQueryData("study", "birth");
        table.setFilter("Id", "Equals", bornAnimal);
        Assert.assertEquals("Invalid Birth record", Arrays.asList(bornAnimal), table.getRowDataAsText(0, "Id"));
        Assert.assertEquals("Invalid Birth record", Arrays.asList("C3"), table.getRowDataAsText(0, "cage"));
        Assert.assertEquals("Invalid Birth record", Arrays.asList("795644"), table.getRowDataAsText(0, "project"));
        Assert.assertEquals("Invalid Birth record", Arrays.asList("protocol101"), table.getRowDataAsText(0, "birthProtocol"));

        verifyRowCreated("study", "assignment", bornAnimal, 1);
        verifyRowCreated("study", "protocolAssignment", bornAnimal, 1);
        verifyRowCreated("study", "housing", bornAnimal, 1);
        verifyRowCreated("study", "demographics", bornAnimal, 1);

        log("Verifying Orchard file is created");
        verifyOrchardFileGenerated(bornAnimal);
    }

    @Test
    public void testClinicalObservation()
    {
        String animalId = "TEST4551032";

        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Clinical Cases"));

        //Fill out Clinical Case section with Id, Date, Open Remark
        Ext4FieldRef problem = _helper.getExt4FieldForFormSection("Clinical Case", "Problem Area");
        problem.clickTrigger();
        problem.setValue("General abnormality");
        _helper.setDataEntryField("openRemark", "Clinical Case WorkFlow - Test");
        _helper.setDataEntryField("plan", "Case plan - Test");
        _helper.getExt4FieldForFormSection("Clinical Case", "Open Date").setValue(LocalDateTime.now().minusDays(1).format(_dateFormat));
        setFormElement(Locator.name("Id"), animalId);

        _helper.setDataEntryField("s", "Subjective for " + animalId);
        _helper.setDataEntryField("remark", "Remarks for " + animalId);

        Ext4GridRef observationOrders = _helper.getExt4GridForFormSection("Observation Orders");
        _helper.addRecordToGrid(observationOrders);
        observationOrders.setGridCell(1, "category", "Lameness");
        observationOrders.setGridCell(1, "frequency", "QID");
        submitForm("Submit Final", "Finalize");

        log("Verifying Active Clinical Observation Orders");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Clinical Observation Orders"));
        DataRegionTable table = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        table.setFilter("Id", "Equals", animalId);

        List<String> expected = Arrays.asList("Activity", "Appetite", "BCS", "Hydration", "Stool", "Verified Id?", "Lameness");
        List<String> actual = table.getColumnDataAsText("category");
        Collections.sort(expected);
        Collections.sort(actual);

        Assert.assertEquals("Incorrect active clinical observation orders", expected, actual);

        log("Verifying Today's Observation Schedule");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Today's Observation Schedule"));
        table = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        table.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Incorrect rows in Today's Observation Schedule", 4, table.getDataRowCount());
        Assert.assertEquals("Incorrect observation title", "Daily Clinical Observations; Lameness", table.getDataAsText(0, "observationList"));
        Assert.assertEquals("Status is not updated", "", table.getDataAsText(0, "observationStatus"));

        // Capture existing observation-form tasks so we can confirm that entering scheduled
        // observations groups them onto the form's task without leaving an empty task behind.
        Set<String> obsTasksBefore = getObservationFormTaskIds();
        table.link(0, "observationRecord").click();

        switchToWindow(1);
        waitForText(animalId);
        Ext4GridRef observation = _helper.getExt4GridForFormSection("Observations");
        observation.setGridCell(1, "observation", "Lame on left leg");
        observation.setGridCellJS(1, "remark", "remark for lameness");

        observation.setGridCell(2, "observation", "0-1 Extremely Lethargic");
        observation.setGridCellJS(2, "remark", "remark for activity");

        observation.setGridCell(3, "observation", "Normal to low");
        observation.setGridCellJS(3, "remark", "remark for Appetite");

        observation.setGridCell(4, "observation", "2.5");
        observation.setGridCellJS(4, "remark", "remark for BCS");

        observation.setGridCell(5, "observation", "10%");
        observation.setGridCellJS(5, "remark", "remark for Hydration");

        observation.setGridCell(6, "observation", "M/F");
        observation.setGridCellJS(6, "remark", "remark for Stool");

        observation.setGridCell(7, "observation", "No");
        observation.setGridCellJS(7, "remark", "remark for Verified Id?");
        submitForm("Submit Final", "Finalize");

        table = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        Assert.assertEquals("Status is not updated", "Completed", table.getDataAsText(0, "observationStatus"));

        // This animal has a single clinical case, so every scheduled observation belongs to that one
        // order group and stays on the form's task: one task group, and no empty task created.
        verifyScheduledObservationTaskGrouping(animalId, obsTasksBefore, 1);

        log("Closing the case");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Clinical Cases"));
        DataRegionTable activeClinicalCases = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        // Other tests leave their cases open, so row 0 is this animal's case only once the report is scoped to it
        activeClinicalCases.setFilter("Id", "Equals", animalId);
        activeClinicalCases.link(0, "caseCheck").click();
        switchToWindow(2);

        waitForText(animalId);
        waitForValidationToClear("Id is required");
        _helper.setDataEntryField("s", "Closing the case");
        waitForValidationToClear("Subjective: WARN: Must enter at least one comment");
        waitAndClick(Ext4Helper.Locators.ext4Button("Edit"));
        _helper.getExt4FieldForFormSection("Clinical Case", "Close Date").setValue(LocalDateTime.now().format(_dateFormat));
        _helper.setDataEntryField("closeRemark", "Case closed.");

        submitForm("Submit Final", "Finalize");

        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Clinical Cases"));
        ParticipantViewPage<?> reportPage = new AnimalHistoryPage<>(getDriver()).clickCategoryTab("Clinical")
                .clickReportTab("All Clinical Cases");
        table = reportPage.getActiveReportDataRegion();
        table.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Case not closed correctly ", LocalDateTime.now().format(_dateFormat) + " 00:00", table.getDataAsText(0, "enddate"));
    }

    @Test
    public void testBulkClinicalEntry()
    {
        String animalId = "44443";
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Bulk Clinical Entry"));

        Ext4GridRef observationOrders = _helper.getExt4GridForFormSection("Observation Orders");
        _helper.addRecordToGrid(observationOrders);
        observationOrders.setGridCell(1, "Id", animalId);
        observationOrders.setGridCell(1, "category", "Dental/Oral Observations");
        observationOrders.setGridCell(1, "frequency", "TID");
        waitAndClick(_helper.getDataEntryButton("Submit for Review"));
        Window<?> submitForReview = new Window<>("Submit For Review", getDriver());
        _ext4Helper.selectComboBoxItem("Assign To:", Ext4Helper.TextMatchTechnique.CONTAINS, NIRC_VET_NAME);
        submitForReview.clickButton("Submit");

        goToEHRFolder();
        impersonate(NIRC_FULL_SUBMITTER_VET);
        waitAndClickAndWait(Locator.linkContainingText("My Review Tasks"));
        DataRegionTable taskTable = new DataRegionTable.DataRegionFinder(getDriver()).withName("query").waitFor();
        taskTable.link(0, "rowid").click();
        waitAndClickAndWait(Locator.linkWithText("Edit"));
        submitForm("Submit Final", "Finalize");
        stopImpersonating();

        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Today's Observation Schedule"));
        DataRegionTable table = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        table.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Incorrect number of rows(TID) for " + animalId, 3, table.getDataRowCount());

        table.link(0, "observationRecord").click();
        switchToWindow(1);
        waitForText(animalId);
        Ext4GridRef observation = _helper.getExt4GridForFormSection("Observations");
        observation.setGridCell(1, "observation", "Fractured Tooth");
        observation.setGridCellJS(1, "remark", "remark for " + animalId);
        submitForm("Submit Final", "Finalize");

        table = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        table.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Status is not updated ", "Completed", table.getDataAsText(0, "observationStatus"));
    }

    // The ehr.tasks formtype for the clinical observations data entry form (NIRCClinicalObservationsFormType.NAME).
    private static final String NIRC_OBSERVATIONS_FORM_TYPE = "Observations";

    // Valid Observation/Score values keyed by daily clinical observation category. The Observation/Score
    // field is category-dependent, so each value must be legal for its category.
    private static final Map<String, String> NIRC_DAILY_OBS_VALUES = Map.of(
            "Activity", "0-1 Extremely Lethargic",
            "Appetite", "Normal to low",
            "BCS", "2.5",
            "Hydration", "10%",
            "Stool", "M/F",
            "Verified Id?", "No");

    @Test
    public void testScheduledObservationTaskGrouping()
    {
        String animalId = taskGroupAnimalId;

        // Two concurrent clinical cases for the same animal each generate their own set of daily
        // observation orders at the same scheduled slot (today at 8:00 AM). A single schedule entry
        // therefore matches two orders per category, each carrying a distinct order taskid. The entered
        // observations must be grouped by that order taskid -- the first group reuses the form's own
        // task and the second gets a freshly created task -- so the entries end up under exactly two
        // tasks with no empty task left behind.
        // The first case finalizes through the normal "Finalize Form" confirmation. The second case is for
        // the same animal and problem area, so its submission instead raises the "Similar Case Exists"
        // confirmation -- acknowledge that one to finalize it.
        createClinicalCase(animalId, "Finalize");
        createClinicalCase(animalId, "Similar Case Exists");

        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Today's Observation Schedule"));
        DataRegionTable table = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        table.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Both cases' orders should collapse to a single schedule row for " + animalId, 1, table.getDataRowCount());

        Set<String> obsTasksBefore = getObservationFormTaskIds();
        table.link(0, "observationRecord").click();
        switchToWindow(1);
        waitForText(animalId);
        enterScheduledObservations();

        // Each of the six daily categories matched two orders, so two entries per category were created,
        // grouped into exactly two tasks (one per originating order taskid) with no empty task.
        verifyScheduledObservationTaskGrouping(animalId, obsTasksBefore, 2);

        Map<String, Integer> entriesPerCategory = new HashMap<>();
        for (Map<String, Object> row : getClinicalObservations(animalId))
        {
            entriesPerCategory.merge(String.valueOf(row.get("category")), 1, Integer::sum);
            // A scheduled observation takes its type from the originating order, which the daily clinical
            // observation orders create as Clinical.
            Assert.assertEquals("Scheduled observation for category " + row.get("category") + " should be Clinical",
                    "Clinical", String.valueOf(row.get("type")));
        }
        Assert.assertEquals("Expected the six daily observation categories", NIRC_DAILY_OBS_VALUES.size(), entriesPerCategory.size());
        entriesPerCategory.forEach((category, count) ->
                Assert.assertEquals("Expected two entries (one per matching order) for category " + category, Integer.valueOf(2), count));
    }

    // The observation ordered for both animals of the shared-order pair, and a valid Observation/Score for it.
    private static final String SHARED_ORDER_CATEGORY = "Dental/Oral Observations";
    private static final String SHARED_ORDER_OBSERVATION = "Fractured Tooth";
    private static final String EDITED_REMARK = "remark edited before finalizing";

    @Test
    public void testScheduledObservationStaysWithItsAnimal()
    {
        // An observation order's taskid identifies the ordering session, not the animal, so ordering for
        // several animals at once leaves them all with the same order taskid. Recording from the schedule
        // opens the form for one animal and passes that taskid to the server, which must still confine the
        // entry to the animal the form was opened for.
        log("Ordering the same observation for two animals in one submission");
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Bulk Clinical Entry"));

        Ext4GridRef observationOrders = _helper.getExt4GridForFormSection("Observation Orders");
        addObservationOrderRow(observationOrders, sharedOrderAnimalId);
        addObservationOrderRow(observationOrders, sharedOrderOtherAnimalId);
        submitForm("Submit Final", "Finalize");

        List<Map<String, Object>> orders = getObservationOrders(sharedOrderAnimalId, sharedOrderOtherAnimalId);
        Assert.assertEquals("Expected one observation order per animal", 2, orders.size());

        Map<String, String> orderIdByAnimal = new HashMap<>();
        Set<String> orderTaskIds = new HashSet<>();
        for (Map<String, Object> order : orders)
        {
            orderIdByAnimal.put(String.valueOf(order.get("Id")), String.valueOf(order.get("objectid")));
            orderTaskIds.add(String.valueOf(order.get("taskid")));
        }
        Assert.assertEquals("The two orders should share the submitting form's taskid, which is what puts the "
                + "entry at risk of crossing animals", 1, orderTaskIds.size());

        log("Recording the scheduled observation for " + sharedOrderAnimalId + " only");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Today's Observation Schedule"));
        DataRegionTable table = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        table.setFilter("Id", "Equals", sharedOrderAnimalId);
        Assert.assertEquals("Expected a single scheduled slot for " + sharedOrderAnimalId, 1, table.getDataRowCount());

        table.link(0, "observationRecord").click();
        switchToWindow(1);
        waitForText(sharedOrderAnimalId);
        Ext4GridRef observation = _helper.getExt4GridForFormSection("Observations");
        Assert.assertEquals("The form should open with only the animal it was launched for", 1, observation.getRowCount());
        observation.setGridCell(1, "observation", SHARED_ORDER_OBSERVATION);
        observation.setGridCellJS(1, "remark", "remark for " + sharedOrderAnimalId);
        submitForm("Submit Final", "Finalize");

        List<Map<String, Object>> entered = getClinicalObservations(sharedOrderAnimalId);
        Assert.assertEquals("Expected the single entered observation for " + sharedOrderAnimalId, 1, entered.size());
        Assert.assertEquals("Entered observation has the wrong category", SHARED_ORDER_CATEGORY, String.valueOf(entered.get(0).get("category")));
        Assert.assertEquals("The entry should be filed against the animal's own observation order",
                orderIdByAnimal.get(sharedOrderAnimalId), String.valueOf(entered.get(0).get("orderId")));

        Assert.assertTrue("Recording an observation for " + sharedOrderAnimalId + " must not create one for "
                + sharedOrderOtherAnimalId + ", whose order only shares the same taskid",
                getClinicalObservations(sharedOrderOtherAnimalId).isEmpty());
    }

    @Test
    public void testDailyObsOrdersNotDuplicatedOnCaseUpdate()
    {
        String animalId = dailyOrderAnimalId;
        submitClinicalCaseForReview(animalId);

        Map<String, Object> clinicalCase = getClinicalCase(animalId);
        String caseId = String.valueOf(clinicalCase.get("caseid"));
        String taskId = String.valueOf(clinicalCase.get("taskid"));
        Assert.assertEquals("Case should await review", EHRQCState.REVIEW_REQUIRED.label, String.valueOf(clinicalCase.get("QCState/Label")));
        assertOneDailyObsOrderPerCategory(caseId, EHRQCState.REVIEW_REQUIRED.label);

        log("Completing the reviewed case as the assigned vet");
        impersonate(NIRC_FULL_SUBMITTER_VET);
        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "dataEntryForm", Map.of("formType", "Clinical Cases", "taskid", taskId)));
        submitForm("Submit Final", "Finalize");
        stopImpersonating();

        clinicalCase = getClinicalCase(animalId);
        Assert.assertEquals("Reviewed case should be Completed", EHRQCState.COMPLETED.label, String.valueOf(clinicalCase.get("QCState/Label")));
        assertOneDailyObsOrderPerCategory(caseId, EHRQCState.COMPLETED.label);

        // The case form sends its loaded orders as ordersInTransaction, which masked orders the server failed to find
        log("Updating the open case outside the case form");
        String[] fields = {"lsid", "Id", "date", "category", "caseid", "performedby", "taskid", FIELD_QCSTATELABEL, "plan"};
        Object[][] data = {{clinicalCase.get("lsid"), animalId, clinicalCase.get("date"), clinicalCase.get("category"), caseId,
                clinicalCase.get("performedby"), taskId, EHRQCState.COMPLETED.label, "Updated plan for " + animalId}};
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareUpdateCommand("study", "cases", "lsid", fields, data, null), getExtraContext());

        assertOneDailyObsOrderPerCategory(caseId, EHRQCState.COMPLETED.label);
    }

    @Test
    public void testCaseUpdateLinkFollowsReviewState()
    {
        String reviewCaseId = insertCaseOnTask(caseLinkAnimalId, EHRQCState.REVIEW_REQUIRED.label);
        String completedCaseId = insertCaseOnTask(caseLinkAnimalId, EHRQCState.COMPLETED.label);
        String reviewTaskId = String.valueOf(getCaseRow(reviewCaseId).get("taskid"));

        String reviewHref = getCaseUpdateHref(reviewCaseId).toLowerCase();
        Assert.assertTrue("A case in review should open its own task: " + reviewHref, reviewHref.contains("taskid=" + reviewTaskId.toLowerCase()));
        Assert.assertFalse("A case in review should not open a new task: " + reviewHref, reviewHref.contains("caseid="));

        String completedHref = getCaseUpdateHref(completedCaseId).toLowerCase();
        Assert.assertTrue("A completed case should open a new task: " + completedHref, completedHref.contains("caseid=" + completedCaseId.toLowerCase()) && completedHref.contains("edit=true"));
    }

    @Test
    public void testCaseStatusOnlyChangedByOwnTask()
    {
        String review = EHRQCState.REVIEW_REQUIRED.label;
        String completed = EHRQCState.COMPLETED.label;
        String caseId = insertCaseOnTask(caseGuardAnimalId, review);
        String taskId = String.valueOf(getCaseRow(caseId).get("taskid"));
        String otherTaskId = UUID.randomUUID().toString().toUpperCase();

        log("Another task's form can't finalize an unchanged case");
        assertNull(saveCaseFromTask(caseId, otherTaskId, completed, new String[0], new Object[0]));
        assertCaseState(caseId, taskId, review);

        log("Another task's form can't change the case's status along with its fields");
        String error = saveCaseFromTask(caseId, otherTaskId, completed, new String[]{"plan"}, new Object[]{"Plan finalized from another task"});
        Assert.assertTrue("Unexpected error: " + error, error != null && error.contains("belongs to another task with " + review + " status"));
        assertCaseState(caseId, taskId, review);

        log("Another task's form can edit the case at its current status");
        assertNull(saveCaseFromTask(caseId, otherTaskId, review, new String[]{"plan"}, new Object[]{"Plan from another task"}));
        assertEquals("The edit should save", "Plan from another task", getCaseRow(caseId).get("plan"));
        assertCaseState(caseId, taskId, review);

        log("The case's own task finalizes it");
        assertNull(saveCaseFromTask(caseId, taskId, completed, new String[]{"plan"}, new Object[]{"Plan from its own task"}));
        assertCaseState(caseId, taskId, completed);

        log("Another task's form can't send an unchanged completed case back to review");
        assertNull(saveCaseFromTask(caseId, otherTaskId, review, new String[0], new Object[0]));
        assertCaseState(caseId, taskId, completed);

        String caseFormTaskId = UUID.randomUUID().toString().toUpperCase();
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("ehr", "tasks", "taskid",
                new String[]{"taskid", "title", "formtype", "category", FIELD_QCSTATELABEL},
                new Object[][]{{caseFormTaskId, "Clinical Cases", "Clinical Cases", "Task", review}}), getExtraContext().put("targetQC", review));

        log("A case form keeps a completed case's status and task unless the user moves it");
        assertNull(saveCaseFromTask(caseId, caseFormTaskId, review, new String[]{"plan"}, new Object[]{"Plan kept completed"}));
        assertEquals("The edit should save", "Plan kept completed", getCaseRow(caseId).get("plan"));
        assertCaseState(caseId, taskId, completed);

        log("A draft can't take a completed case back to In Progress");
        String draft = EHRQCState.IN_PROGRESS.label;
        assertNull(saveCaseFromTask(caseId, taskId, draft, new String[0], new Object[0]));
        assertCaseState(caseId, taskId, completed);
        error = saveCaseFromTask(caseId, taskId, draft, new String[]{"plan"}, new Object[]{"Plan from a draft"});
        Assert.assertTrue("Unexpected error: " + error, error != null && error.contains("A draft can't change the case"));
        assertCaseState(caseId, taskId, completed);

        log("Moving the case sends it to review on the case form's task");
        assertNull(saveCaseFromTask(caseId, caseFormTaskId, review, new String[]{"plan"}, new Object[]{"Plan for review"}, true));
        assertCaseState(caseId, caseFormTaskId, review);
    }

    private void assertCaseState(String caseId, String taskId, String qcLabel)
    {
        Map<String, Object> row = getCaseRow(caseId);
        assertEquals("The case should stay on its own task", taskId, row.get("taskid"));
        assertEquals("Unexpected case status", qcLabel, row.get("QCState/Label"));
    }

    @Test
    public void testSameDayCaseCloseRemovesUnstartedOrders()
    {
        // Opening the case adds its daily orders starting tomorrow; one added order has already started, the other is unstarted but observed.
        String caseId = insertCaseOnTask(caseCloseAnimalId, EHRQCState.REVIEW_REQUIRED.label);
        String taskId = String.valueOf(getCaseRow(caseId).get("taskid"));
        String startedOrderId = UUID.randomUUID().toString();
        String observedOrderId = UUID.randomUUID().toString();
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "observation_order", "lsid",
                new String[]{"Id", "date", "category", "frequency", "caseid", "taskid", FIELD_QCSTATELABEL, FIELD_OBJECTID, "performedby"},
                new Object[][]{
                        {caseCloseAnimalId, LocalDateTime.now().minusHours(1), SHARED_ORDER_CATEGORY, "SID", caseId, taskId, EHRQCState.REVIEW_REQUIRED.label, startedOrderId, 1004},
                        {caseCloseAnimalId, LocalDate.now().plusDays(1).atTime(8, 0), SHARED_ORDER_CATEGORY, "SID", caseId, taskId, EHRQCState.REVIEW_REQUIRED.label, observedOrderId, 1004}}),
                getExtraContext().put("targetQC", EHRQCState.REVIEW_REQUIRED.label));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "clinical_observations", "lsid",
                new String[]{"Id", "date", "category", "observation", "caseid", "orderId", "taskid", FIELD_QCSTATELABEL, FIELD_OBJECTID, "performedby"},
                new Object[][]{{caseCloseAnimalId, new Date(), SHARED_ORDER_CATEGORY, "Normal", caseId, observedOrderId, taskId, EHRQCState.REVIEW_REQUIRED.label, UUID.randomUUID().toString(), 1004}}),
                getExtraContext().put("targetQC", EHRQCState.REVIEW_REQUIRED.label));
        Object observedOrderStart = getCaseObservationOrders(caseId).stream().filter(o -> observedOrderId.equals(String.valueOf(o.get("objectid")))).findFirst().orElseThrow().get("date");

        log("Closing the case the day it opened");
        assertNull(saveCaseFromTask(caseId, taskId, EHRQCState.COMPLETED.label, new String[]{"enddate", "closeRemark"}, new Object[]{new Date(), "Closed the day it opened"}));

        Map<String, Map<String, Object>> orders = getCaseObservationOrders(caseId).stream().collect(Collectors.toMap(o -> String.valueOf(o.get("objectid")), o -> o));
        assertEquals("Only the started and observed orders should remain", Set.of(startedOrderId, observedOrderId), orders.keySet());
        assertEquals("The started order should end when the case closed", getCaseRow(caseId).get("enddate"), orders.get(startedOrderId).get("enddate"));
        assertEquals("The observed order should end on its start date", observedOrderStart, orders.get(observedOrderId).get("enddate"));
    }

    private List<Map<String, Object>> getCaseObservationOrders(String caseId)
    {
        return executeSelectRowCommand("study", "observation_order", ContainerFilter.Current, "/" + getContainerPath(),
                List.of(new Filter("caseid", caseId)), List.of("objectid", "date", "enddate")).getRows();
    }

    @Test
    public void testRecordProcedureLeavesCaseInReview()
    {
        String caseId = insertCaseOnTask(caseRoundsAnimalId, EHRQCState.REVIEW_REQUIRED.label);
        String caseTaskId = String.valueOf(getCaseRow(caseId).get("taskid"));
        String procedureOrderId = UUID.randomUUID().toString();
        Object procedure = executeSelectRowCommand("ehr_lookups", "procedures", ContainerFilter.Current, "/" + getContainerPath(), List.of(), List.of("rowid"))
                .getRows().getFirst().get("rowid");
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "prc_order", "lsid",
                new String[]{"Id", "date", "windowStart", "windowEnd", "category", "procedure", "caseid", FIELD_QCSTATELABEL, FIELD_OBJECTID, "performedby", "orderedby"},
                new Object[][]{{caseRoundsAnimalId, new Date(), new Date(), LocalDateTime.now().plusDays(1), "Clinical", procedure, caseId, EHRQCState.COMPLETED.label, procedureOrderId, 1004,
                        String.valueOf(_userHelper.getUserId(NIRC_FULL_SUBMITTER_VET))}}),
                getExtraContext());

        log("Recording the procedure through Clinical Rounds, a new task");
        beginAt(String.format("%s/query-executeQuery.view?schemaName=study&query.queryName=prc_order&query.columns=objectid,procedureRecord&query.objectid~eq=%s", getContainerPath(), procedureOrderId));
        beginAt(new DataRegionTable("query", this).link(0, "procedureRecord").getAttribute("href"));
        submitForm("Submit Final", "Finalize");
        waitFor(() -> !executeSelectRowCommand("study", "prc", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("Id", caseRoundsAnimalId))).getRows().isEmpty(),
                "The procedure was not saved", WAIT_FOR_PAGE);

        assertCaseState(caseId, caseTaskId, EHRQCState.REVIEW_REQUIRED.label);
    }

    @Test
    public void testCaseReviewRoundTripKeepsTasksInSync()
    {
        String animalId = caseRoundTripAnimalId;
        String review = EHRQCState.REVIEW_REQUIRED.label;
        String completed = EHRQCState.COMPLETED.label;

        log("Opening the case for review");
        submitClinicalCaseForReview(animalId);
        waitFor(() -> !executeSelectRowCommand("study", "cases", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("Id", animalId))).getRows().isEmpty(),
                "The case was not saved", WAIT_FOR_PAGE);
        String caseId = String.valueOf(getClinicalCase(animalId).get("caseid"));
        String firstTaskId = waitForCaseStatus(caseId, review);
        assertTaskInSync(firstTaskId, review);

        log("The vet completes the case from its own task");
        finalizeCaseAsVet(caseId, animalId, firstTaskId);
        assertEquals("The case should stay on its own task", firstTaskId, waitForCaseStatus(caseId, completed));
        assertTaskInSync(firstTaskId, completed);

        log("Case Update sends the completed case back to review on a new task");
        impersonate(NIRC_FULL_SUBMITTER_VET_TECH);
        openCaseUpdate(caseId, animalId);
        clickCaseEdit();
        _helper.setDataEntryField("plan", "Plan revised for review of " + animalId);
        _helper.setDataEntryField("remark", "Back to review for " + animalId);
        submitForReviewToVet(false);
        new Window.WindowFinder(getDriver()).withTitle("Case Status").waitFor().clickButton("Move Whole Case");
        stopImpersonating();
        String secondTaskId = waitForCaseStatus(caseId, review);
        Assert.assertNotEquals("Case Update should move the case to its new task", firstTaskId, secondTaskId);
        assertEquals("The case edit should save", "Plan revised for review of " + animalId, getCaseRow(caseId).get("plan"));
        assertTaskInSync(secondTaskId, review);
        assertTaskInSync(firstTaskId, completed);

        log("The vet completes the case again from its new task");
        finalizeCaseAsVet(caseId, animalId, secondTaskId);
        assertEquals("The case should stay on its new task", secondTaskId, waitForCaseStatus(caseId, completed));
        assertTaskInSync(secondTaskId, completed);
        assertTaskInSync(firstTaskId, completed);
        assertOneDailyObsOrderPerCategory(caseId, completed);
    }

    // Opens the case's Case Update link as the current user and waits for the form to load the case.
    private void openCaseUpdate(String caseId, String animalId)
    {
        beginAt(getCaseUpdateHref(caseId));
        waitForText(animalId);
        waitForValidationToClear("Id is required");
    }

    private void clickCaseEdit()
    {
        waitForElement(Ext4Helper.Locators.ext4Button("Edit"));
        Ext4Helper.Locators.ext4Button("Edit").findElement(getDriver()).click();
        if (Boolean.TRUE.equals(_helper.getExt4FieldForFormSection("Clinical Case", "Case Plan").isDisabled()))
            Ext4Helper.Locators.ext4Button("Edit").findElement(getDriver()).click();
    }

    // A case in review opens its own task from Case Update, so this also proves the link follows the case to the task the vet completes.
    private void finalizeCaseAsVet(String caseId, String animalId, String taskId)
    {
        impersonate(NIRC_FULL_SUBMITTER_VET);
        String href = getCaseUpdateHref(caseId);
        Assert.assertTrue("Case Update should open the case's task " + taskId + ": " + href, href.toLowerCase().contains("taskid=" + taskId.toLowerCase()));
        openCaseUpdate(caseId, animalId);
        submitForm("Submit Final", "Finalize");
        stopImpersonating();
    }

    // Waits for the case to reach qcLabel and returns the task that now holds it.
    private String waitForCaseStatus(String caseId, String qcLabel)
    {
        waitFor(() -> qcLabel.equals(getCaseRow(caseId).get("QCState/Label")), "The case did not reach " + qcLabel, WAIT_FOR_PAGE);
        return String.valueOf(getCaseRow(caseId).get("taskid"));
    }

    // The task and every record on it, including the case remarks that each form requires, share one status.
    private void assertTaskInSync(String taskId, String qcLabel)
    {
        String containerPath = "/" + getContainerPath();
        Map<String, Object> task = executeSelectRowCommand("ehr", "tasks", ContainerFilter.Current, containerPath, List.of(new Filter("taskid", taskId)), List.of("qcstate/Label")).getRows().getFirst();
        assertEquals("Unexpected status for task " + taskId, qcLabel, task.get("qcstate/Label"));

        Assert.assertFalse("Task " + taskId + " should hold the case's remarks",
                executeSelectRowCommand("study", "clinremarks", ContainerFilter.Current, containerPath, List.of(new Filter("taskid", taskId))).getRows().isEmpty());
        for (String dataset : List.of("cases", "clinremarks", "observation_order"))
        {
            for (Map<String, Object> row : executeSelectRowCommand("study", dataset, ContainerFilter.Current, containerPath, List.of(new Filter("taskid", taskId)), List.of("QCState/Label")).getRows())
                assertEquals(dataset + " record is out of sync with task " + taskId, qcLabel, row.get("QCState/Label"));
        }
    }

    // Inserts a clinical case on a task of its own, as the case forms do.
    private String insertCaseOnTask(String animalId, String qcLabel)
    {
        String taskId = UUID.randomUUID().toString().toUpperCase();
        String caseId = UUID.randomUUID().toString().toUpperCase();
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("ehr", "tasks", "taskid",
                new String[]{"taskid", "title", "formtype", "category", "caseid", FIELD_QCSTATELABEL},
                new Object[][]{{taskId, "Clinical Cases", "Clinical Cases", "Task", caseId, qcLabel}}), getExtraContext().put("targetQC", qcLabel));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "cases", "lsid",
                new String[]{"Id", "date", "category", "problemCategory", "openRemark", "performedby", "taskid", "caseid", FIELD_OBJECTID, FIELD_QCSTATELABEL},
                new Object[][]{{animalId, new Date(), "Clinical", "General abnormality", "Case for " + animalId, 1004, taskId, caseId, caseId, qcLabel}}),
                getExtraContext().put("targetQC", qcLabel));
        return caseId;
    }

    private @Nullable String saveCaseFromTask(String caseId, String taskId, String targetQC, String[] fields, Object[] values)
    {
        return saveCaseFromTask(caseId, taskId, targetQC, fields, values, false);
    }

    // Saves the case the way a form on taskId's task does, with moveCase as the status dialog's choice. Runs as a vet, since closing a case needs one. Returns the save's error, if any.
    private @Nullable String saveCaseFromTask(String caseId, String taskId, String targetQC, String[] fields, Object[] values, boolean moveCase)
    {
        String[] allFields = Stream.concat(Stream.of("lsid", "taskid"), Arrays.stream(fields)).toArray(String[]::new);
        Object[] allValues = Stream.concat(Stream.of(getCaseRow(caseId).get("lsid"), taskId), Arrays.stream(values)).toArray();
        SimplePostCommand command = getApiHelper().prepareUpdateCommand("study", "cases", "lsid", allFields, new Object[][]{allValues}, null);
        command.setJsonObject(command.getJsonObject().put("extraContext", getExtraContext().put("targetQC", targetQC).put("moveCase", moveCase)));
        // Shares the browser's session, so the impersonation must end here
        Connection connection = createDefaultConnection();
        try
        {
            connection.impersonate(NIRC_FULL_SUBMITTER_VET);
            try
            {
                command.execute(connection, getContainerPath());
                return null;
            }
            catch (CommandException e)
            {
                return e.getMessage();
            }
            finally
            {
                connection.stopImpersonating();
            }
        }
        catch (IOException | CommandException e)
        {
            throw new RuntimeException(e);
        }
    }

    private Map<String, Object> getCaseRow(String caseId)
    {
        return executeSelectRowCommand("study", "cases", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("objectid", caseId)),
                List.of("lsid", "taskid", "plan", "enddate", "QCState/Label")).getRows().getFirst();
    }

    private String getCaseUpdateHref(String caseId)
    {
        beginAt(String.format("%s/query-executeQuery.view?schemaName=study&query.queryName=cases&query.columns=objectid,caseCheck&query.objectid~eq=%s", getContainerPath(), caseId));
        return new DataRegionTable("query", this).link(0, "caseCheck").getAttribute("href");
    }

    @Test
    public void testScheduledObservationsNotDuplicatedOnResave()
    {
        String animalId = resaveAnimalId;

        // Two cases give each daily category two orders in the same slot, so every entry is copied to the second order
        createClinicalCase(animalId, "Finalize");
        createClinicalCase(animalId, "Similar Case Exists");
        int expectedPerEntry = NIRC_DAILY_OBS_VALUES.size() * 2;

        Set<String> draftTaskIds = saveScheduledObservationDraft(animalId, expectedPerEntry);
        Map<String, String> orderIdByObservation = getOrderIdByObservation(animalId);

        // Either draft task shows up in My Tasks; finalizing one has to complete the copies on the other
        log("Reopening one draft task and finalizing it");
        String draftTaskId = draftTaskIds.iterator().next();
        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "dataEntryForm", Map.of("formType", NIRC_OBSERVATIONS_FORM_TYPE, "taskid", draftTaskId)));
        Ext4GridRef observation = _helper.getExt4GridForFormSection("Observations");
        String editedCategory = String.valueOf(observation.getFieldValue(1, "category"));
        observation.setGridCellJS(1, "remark", EDITED_REMARK);
        submitForm("Submit Final", "Finalize");
        if (!waitFor(() -> countCompletedObservations(animalId) >= expectedPerEntry, WAIT_FOR_PAGE))
            Assert.fail("Finalizing one draft task did not complete the copies on the other: " + executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(),
                    List.of(new Filter("Id", animalId)), List.of("objectid", "taskid", "category", "QCState/Label", "date", "scheduledDate", "observation", "remark", "performedby", "orderId")).getRows());
        Assert.assertEquals("Finalizing the draft must not copy the observations again", orderIdByObservation, getOrderIdByObservation(animalId));
        Assert.assertEquals("The remark edited before finalizing should reach the copy on the other task", List.of(EDITED_REMARK, EDITED_REMARK),
                executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(),
                        List.of(new Filter("Id", animalId), new Filter("category", editedCategory)), List.of("remark")).getRows().stream()
                        .map(row -> String.valueOf(row.get("remark"))).toList());
        assertOneObservationPerOrder(animalId);
        Map<String, Long> groupSizes = executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(),
                List.of(new Filter("Id", animalId)), List.of("observationGroupId")).getRows().stream()
                .collect(Collectors.groupingBy(row -> String.valueOf(row.get("observationGroupId")), Collectors.counting()));
        Assert.assertFalse("Every scheduled observation should belong to a group", groupSizes.containsKey("null"));
        Assert.assertEquals("Each entry should share one group with its copy for the other case", Collections.nCopies(NIRC_DAILY_OBS_VALUES.size(), 2L), new ArrayList<>(groupSizes.values()));
        for (Map<String, Object> task : executeSelectRowCommand("ehr", "tasks", ContainerFilter.Current, "/" + getContainerPath(),
                List.of(new Filter("taskid", String.join(";", draftTaskIds), Filter.Operator.IN)), List.of("taskid", "QCState/Label")).getRows())
            Assert.assertEquals("Draft task " + task.get("taskid") + " should be Completed", EHRQCState.COMPLETED.label, String.valueOf(task.get("QCState/Label")));
        closeExtraWindows();

        // Every order is already observed, so each later entry is filed once, against the first order. The third
        // entry also covers the schedule view returning an order once per observation already recorded against it.
        for (int entry = 2; entry <= 3; entry++)
        {
            log("Entering the same scheduled slot again (entry " + entry + ")");
            openScheduledObservationForm(animalId);
            enterScheduledObservations();
            int expectedTotal = expectedPerEntry + (entry - 1) * NIRC_DAILY_OBS_VALUES.size();
            waitFor(() -> getClinicalObservations(animalId).size() >= expectedTotal, "Re-entered observations were not saved", WAIT_FOR_PAGE);
            Assert.assertEquals("Re-entering an observed slot should add one observation per category", expectedTotal, getClinicalObservations(animalId).size());
            closeExtraWindows();
        }
    }

    private Map<String, Object> getClinicalCase(String animalId)
    {
        List<Map<String, Object>> cases = executeSelectRowCommand("study", "cases", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("Id", animalId)),
                List.of("lsid", "Id", "date", "category", "caseid", "performedby", "taskid", "QCState/Label")).getRows();
        Assert.assertEquals("Expected a single case for " + animalId, 1, cases.size());
        return cases.getFirst();
    }

    @Test
    public void testScheduledObservationGroupDeletedWithItsEntry() throws Exception
    {
        String animalId = groupDeleteAnimalId;

        createClinicalCase(animalId, "Finalize");
        createClinicalCase(animalId, "Similar Case Exists");
        Set<String> draftTaskIds = saveScheduledObservationDraft(animalId, NIRC_DAILY_OBS_VALUES.size() * 2);

        // Deleting one task's observations must take the copies on the other task with them, and that task once it is empty
        Iterator<String> tasks = draftTaskIds.iterator();
        String deletedTaskId = tasks.next();
        String copyTaskId = tasks.next();
        log("Deleting the observations on one draft task");
        getApiHelper().deleteAllRecords("study", "clinical_observations", new Filter("taskid", deletedTaskId));

        Assert.assertEquals("Deleting an entry should delete its copies on the other task", List.of(), getClinicalObservations(animalId));
        Assert.assertEquals("The task left empty by the deleted copies should be deleted", 0,
                executeSelectRowCommand("ehr", "tasks", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("taskid", copyTaskId))).getRowCount().intValue());
    }

    @Test
    public void testScheduledObservationGroupEditSurvivesSharedTask()
    {
        String animalId = sharedTaskGroupAnimalId;

        // Two orders from one submission share its taskid, so two of the group's observations land on one task
        log("Ordering the same observation twice in one submission and once in another");
        orderSharedCategoryObservations(animalId, 2);
        orderSharedCategoryObservations(animalId, 1);

        saveScheduledObservationDraft(animalId, 3);
        Map<String, List<String>> objectIdsByTask = getClinicalObservations(animalId, "objectid", "taskid").stream()
                .collect(Collectors.groupingBy(row -> String.valueOf(row.get("taskid")), Collectors.mapping(row -> String.valueOf(row.get("objectid")), Collectors.toList())));
        String sharedTaskId = objectIdsByTask.entrySet().stream().filter(e -> e.getValue().size() == 2).map(Map.Entry::getKey).findFirst()
                .orElseThrow(() -> new AssertionError("Expected two of the group's observations on one task: " + objectIdsByTask));
        String otherTaskObjectId = objectIdsByTask.entrySet().stream().filter(e -> !e.getKey().equals(sharedTaskId)).map(e -> e.getValue().getFirst()).findFirst().orElseThrow();

        log("Editing one of the two observations on the shared task and finalizing it");
        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "dataEntryForm", Map.of("formType", NIRC_OBSERVATIONS_FORM_TYPE, "taskid", sharedTaskId)));
        Ext4GridRef observation = _helper.getExt4GridForFormSection("Observations");
        Assert.assertEquals("Expected both of the shared task's observations in the form", 2, observation.getRowCount());
        String editedObjectId = String.valueOf(observation.getFieldValue(1, "objectid"));
        String untouchedObjectId = objectIdsByTask.get(sharedTaskId).stream().filter(id -> !id.equals(editedObjectId)).findFirst().orElseThrow();
        observation.setGridCellJS(1, "remark", EDITED_REMARK);
        submitForm("Submit Final", "Finalize");
        waitFor(() -> countCompletedObservations(animalId) >= 3, "Finalizing the shared task did not complete the group", WAIT_FOR_PAGE);

        // The untouched row is saved by the same batch, so it must neither revert the edit nor receive it
        Map<String, String> remarkByObjectId = getClinicalObservations(animalId, "objectid", "remark").stream()
                .collect(Collectors.toMap(row -> String.valueOf(row.get("objectid")), row -> String.valueOf(row.get("remark"))));
        Assert.assertEquals("The edited observation lost its edit", EDITED_REMARK, remarkByObjectId.get(editedObjectId));
        Assert.assertEquals("The edit should carry to the observation on the other task", EDITED_REMARK, remarkByObjectId.get(otherTaskObjectId));
        Assert.assertEquals("The untouched observation on the edited task should keep its remark", "remark for " + SHARED_ORDER_CATEGORY, remarkByObjectId.get(untouchedObjectId));
        assertTasksQCState(objectIdsByTask.keySet(), EHRQCState.COMPLETED.label);
        closeExtraWindows();
    }

    @Test
    public void testCopyTaskFinalizeLeavesFormTaskWithDrafts() throws Exception
    {
        String animalId = copyTaskDraftAnimalId;

        createClinicalCase(animalId, "Finalize");
        createClinicalCase(animalId, "Similar Case Exists");
        int expectedObservations = NIRC_DAILY_OBS_VALUES.size() * 2;
        Set<String> draftTaskIds = saveScheduledObservationDraft(animalId, expectedObservations);

        // Each entry heads its own group, and the entries stay on the form's task
        Set<String> formTaskIds = executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(),
                List.of(new Filter("Id", animalId)), List.of("objectid", "observationGroupId", "taskid")).getRows().stream()
                .filter(row -> String.valueOf(row.get("objectid")).equals(String.valueOf(row.get("observationGroupId"))))
                .map(row -> String.valueOf(row.get("taskid")))
                .collect(Collectors.toSet());
        Assert.assertEquals("Expected every entry on the form's task", 1, formTaskIds.size());
        String formTaskId = formTaskIds.iterator().next();
        String copyTaskId = draftTaskIds.stream().filter(taskId -> !taskId.equals(formTaskId)).findFirst().orElseThrow();

        log("Adding a draft weight to the form's task");
        String[] draftWeightFields = {"Id", "date", "weight", "taskid", FIELD_QCSTATELABEL, "performedby"};
        Object[][] draftWeightData = {{animalId, new Date(), 7.5, formTaskId, EHRQCState.IN_PROGRESS.label, 1004}};
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "weight", "lsid", draftWeightFields, draftWeightData), getExtraContext());

        log("Finalizing the copy task");
        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "dataEntryForm", Map.of("formType", NIRC_OBSERVATIONS_FORM_TYPE, "taskid", copyTaskId)));
        submitForm("Submit Final", "Finalize");
        waitFor(() -> countCompletedObservations(animalId) >= expectedObservations, "Finalizing the copy task did not complete the entries on the form's task", WAIT_FOR_PAGE);

        assertTasksQCState(Set.of(copyTaskId), EHRQCState.COMPLETED.label);
        assertTasksQCState(Set.of(formTaskId), EHRQCState.IN_PROGRESS.label);
        List<Map<String, Object>> weights = executeSelectRowCommand("study", "weight", ContainerFilter.Current, "/" + getContainerPath(),
                List.of(new Filter("Id", animalId)), List.of("taskid", "QCState/Label")).getRows();
        Assert.assertEquals("Expected the single draft weight", 1, weights.size());
        Assert.assertEquals("The draft weight should stay a draft", EHRQCState.IN_PROGRESS.label, String.valueOf(weights.getFirst().get("QCState/Label")));
        closeExtraWindows();
    }

    // Orders SHARED_ORDER_CATEGORY for the animal count times in one Bulk Clinical Entry submission, so the orders share its taskid.
    private void orderSharedCategoryObservations(String animalId, int count)
    {
        int ordersBefore = getObservationOrders(animalId).size();
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Bulk Clinical Entry"));
        Ext4GridRef observationOrders = _helper.getExt4GridForFormSection("Observation Orders");
        for (int i = 0; i < count; i++)
            addObservationOrderRow(observationOrders, animalId);
        submitForm("Submit Final", "Finalize");
        waitFor(() -> getObservationOrders(animalId).size() >= ordersBefore + count, "Observation orders were not saved", WAIT_FOR_PAGE);
    }

    private void assertTasksQCState(Set<String> taskIds, String expectedQCState)
    {
        List<Map<String, Object>> tasks = executeSelectRowCommand("ehr", "tasks", ContainerFilter.Current, "/" + getContainerPath(),
                List.of(new Filter("taskid", String.join(";", taskIds), Filter.Operator.IN)), List.of("taskid", "QCState/Label")).getRows();
        Assert.assertEquals("Expected every task to exist", taskIds.size(), tasks.size());
        for (Map<String, Object> task : tasks)
            Assert.assertEquals("Task " + task.get("taskid") + " has the wrong QC state", expectedQCState, String.valueOf(task.get("QCState/Label")));
    }

    private void assertOneDailyObsOrderPerCategory(String caseId, String expectedQCState)
    {
        Map<String, Integer> ordersPerCategory = new HashMap<>();
        for (Map<String, Object> order : executeSelectRowCommand("study", "observation_order", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("caseid", caseId)),
                List.of("category", "frequency", "QCState/Label")).getRows())
        {
            Assert.assertEquals("Daily observation order for " + order.get("category") + " should be SID", "SID", String.valueOf(order.get("frequency")));
            Assert.assertEquals("Daily observation order for " + order.get("category") + " should follow the case's QC state", expectedQCState, String.valueOf(order.get("QCState/Label")));
            ordersPerCategory.merge(String.valueOf(order.get("category")), 1, Integer::sum);
        }
        Assert.assertEquals("Expected the daily observation categories for case " + caseId, NIRC_DAILY_OBS_VALUES.keySet(), ordersPerCategory.keySet());
        ordersPerCategory.forEach((category, count) ->
                Assert.assertEquals("Expected one daily order for category " + category, Integer.valueOf(1), count));
    }

    private void assertOneObservationPerOrder(String animalId)
    {
        Map<String, Integer> observationsPerOrder = new HashMap<>();
        getOrderIdByObservation(animalId).values().forEach(orderId -> observationsPerOrder.merge(orderId, 1, Integer::sum));
        observationsPerOrder.forEach((orderId, count) ->
                Assert.assertEquals("Expected one observation for order " + orderId, Integer.valueOf(1), count));
    }

    private Map<String, String> getOrderIdByObservation(String animalId)
    {
        Map<String, String> orderIdByObservation = new HashMap<>();
        for (Map<String, Object> row : getClinicalObservations(animalId))
            orderIdByObservation.put(String.valueOf(row.get("objectid")), String.valueOf(row.get("orderId")));
        return orderIdByObservation;
    }

    private long countCompletedObservations(String animalId)
    {
        return executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("Id", animalId)), List.of("objectid", "QCState/Label"))
                .getRows().stream()
                .filter(row -> EHRQCState.COMPLETED.label.equals(String.valueOf(row.get("QCState/Label"))))
                .count();
    }

    // Saves the slot's observations as a draft from the schedule and returns the tasks they were saved to.
    private Set<String> saveScheduledObservationDraft(String animalId, int expectedObservations)
    {
        log("Saving the scheduled observations as a draft");
        openScheduledObservationForm(animalId);
        fillScheduledObservations();
        waitForFormValidationToClear();
        waitAndClick(Locator.linkWithText("Save Draft"));
        waitFor(() -> String.valueOf(getDriver().getCurrentUrl()).contains("enterData"), "Saving the draft did not return to Enter Data", WAIT_FOR_PAGE);
        waitFor(() -> getClinicalObservations(animalId).size() >= expectedObservations, "Draft observations were not saved", WAIT_FOR_PAGE);
        Assert.assertEquals("Expected one draft observation per order", expectedObservations, getClinicalObservations(animalId).size());
        Set<String> draftTaskIds = getTaskIds(animalId);
        Assert.assertEquals("Expected the draft split across one task per case", 2, draftTaskIds.size());
        return draftTaskIds;
    }

    // Opens the Observations form from the animal's single row on today's observation schedule.
    private void openScheduledObservationForm(String animalId)
    {
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Today's Observation Schedule"));
        DataRegionTable table = new AnimalHistoryPage<>(getDriver()).getActiveReportDataRegion();
        table.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Expected a single scheduled slot for " + animalId, 1, table.getDataRowCount());
        table.link(0, "observationRecord").click();
        switchToWindow(1);
        waitForText(animalId);
    }

    // Appends an observation order row for the animal. SID puts the order on a single 8:00 AM slot, so each
    // animal gets exactly one row on today's observation schedule.
    private void addObservationOrderRow(Ext4GridRef observationOrders, String animalId)
    {
        _helper.addRecordToGrid(observationOrders);
        int row = observationOrders.getRowCount();
        observationOrders.setGridCell(row, "Id", animalId);
        observationOrders.setGridCell(row, "category", SHARED_ORDER_CATEGORY);
        observationOrders.setGridCell(row, "frequency", "SID");
    }

    private List<Map<String, Object>> getObservationOrders(String... animalIds)
    {
        return executeSelectRowCommand("study", "observation_order", ContainerFilter.Current, "/" + getContainerPath(),
                List.of(new Filter("Id", String.join(";", animalIds), Filter.Operator.IN))).getRows();
    }

    // Creates and finalizes a minimal clinical case for the animal. The case's open date is set to
    // yesterday so the auto-generated daily observation orders land on today's observation schedule.
    // confirmWindowTitle is the finalize-confirmation dialog expected on submit: "Finalize" for a brand
    // new case, or "Similar Case Exists" when the animal already has an active case for the same problem.
    private void createClinicalCase(String animalId, String confirmWindowTitle)
    {
        fillClinicalCase(animalId);
        submitForm("Submit Final", confirmWindowTitle);
    }

    private void submitClinicalCaseForReview(String animalId)
    {
        fillClinicalCase(animalId);
        submitForReviewToVet();
    }

    private void submitForReviewToVet()
    {
        submitForReviewToVet(true);
    }

    // A case moving to review from another task asks first, so the page doesn't navigate until that dialog is answered
    private void submitForReviewToVet(boolean waitForPage)
    {
        waitForFormValidationToClear();
        waitAndClick(_helper.getDataEntryButton("Submit for Review"));
        Window<?> submitForReview = new Window<>("Submit For Review", getDriver());
        _ext4Helper.selectComboBoxItem("Assign To:", Ext4Helper.TextMatchTechnique.CONTAINS, NIRC_VET_NAME);
        submitForReview.clickButton("Submit", waitForPage ? getDefaultWaitForPage() : 0);
    }

    private void fillClinicalCase(String animalId)
    {
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Clinical Cases"));
        Ext4FieldRef problem = _helper.getExt4FieldForFormSection("Clinical Case", "Problem Area");
        problem.clickTrigger();
        problem.setValue("General abnormality");
        _helper.setDataEntryField("openRemark", "Clinical Case for " + animalId);
        _helper.setDataEntryField("plan", "Case plan for " + animalId);
        _helper.getExt4FieldForFormSection("Clinical Case", "Open Date").setValue(LocalDateTime.now().minusDays(1).format(_dateFormat));
        setFormElement(Locator.name("Id"), animalId);
        _helper.setDataEntryField("s", "Subjective for " + animalId);
        _helper.setDataEntryField("remark", "Remarks for " + animalId);
    }

    // Fills in the Observations grid opened from the schedule, then submits.
    private void enterScheduledObservations()
    {
        fillScheduledObservations();
        submitForm("Submit Final", "Finalize");
    }

    // Sets a valid value and remark for each category row of the Observations grid, regardless of row order.
    private void fillScheduledObservations()
    {
        Ext4GridRef observation = _helper.getExt4GridForFormSection("Observations");
        int rowCount = observation.getRowCount();
        for (int row = 1; row <= rowCount; row++)
        {
            String category = String.valueOf(observation.getFieldValue(row, "category"));
            String value = NIRC_DAILY_OBS_VALUES.get(category);
            if (value != null)
                observation.setGridCell(row, "observation", value);
            observation.setGridCellJS(row, "remark", "remark for " + category);
        }
    }

    // Asserts that the animal's scheduled observations are grouped under the expected number of distinct
    // tasks and that no observation-form task created while entering them was left empty.
    private void verifyScheduledObservationTaskGrouping(String animalId, Set<String> obsTasksBefore, int expectedTaskGroups)
    {
        List<Map<String, Object>> obsRows = getClinicalObservations(animalId);
        Assert.assertFalse("Expected scheduled clinical observations for " + animalId, obsRows.isEmpty());

        Set<String> taskIds = new HashSet<>();
        for (Map<String, Object> row : obsRows)
        {
            Object taskId = row.get("taskid");
            Assert.assertNotNull("A scheduled observation is missing its taskid", taskId);
            taskIds.add(String.valueOf(taskId));
        }
        Assert.assertEquals("Scheduled observations should be grouped under " + expectedTaskGroups + " task(s)", expectedTaskGroups, taskIds.size());

        // No empty task: every observation-form task created while entering these observations must carry
        // at least one observation. The old behavior abandoned the form's task (leaving it empty) when its
        // entries were moved onto freshly created group tasks.
        Set<String> newObsTasks = new HashSet<>(getObservationFormTaskIds());
        newObsTasks.removeAll(obsTasksBefore);
        Assert.assertFalse("Entering scheduled observations should have created at least one observation task", newObsTasks.isEmpty());
        for (String taskId : newObsTasks)
            Assert.assertTrue("An empty observation task was created: " + taskId, countObservationsForTask(taskId) > 0);
    }

    private List<Map<String, Object>> getClinicalObservations(String animalId)
    {
        // study datasets and ehr.tasks are defined in the EHR study folder, not the project root, so query
        // that container explicitly rather than relying on the default project-scoped overload.
        return executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("Id", animalId))).getRows();
    }

    private List<Map<String, Object>> getClinicalObservations(String animalId, String... columns)
    {
        return executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("Id", animalId)), List.of(columns)).getRows();
    }

    private Set<String> getTaskIds(String animalId)
    {
        return executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("Id", animalId)), List.of("taskid"))
                .getRows().stream().map(row -> String.valueOf(row.get("taskid"))).collect(Collectors.toSet());
    }

    private Set<String> getObservationFormTaskIds()
    {
        Set<String> taskIds = new HashSet<>();
        for (Map<String, Object> row : executeSelectRowCommand("ehr", "tasks", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("formtype", NIRC_OBSERVATIONS_FORM_TYPE))).getRows())
        {
            if (row.get("taskid") != null)
                taskIds.add(String.valueOf(row.get("taskid")));
        }
        return taskIds;
    }

    private int countObservationsForTask(String taskId)
    {
        return executeSelectRowCommand("study", "clinical_observations", ContainerFilter.Current, "/" + getContainerPath(), List.of(new Filter("taskid", taskId))).getRowCount().intValue();
    }

    // Two ehr.observation_types values on either side of the derivation: the first has no category, the second
    // is categorized as Behavior. Both use a free-text Observation/Score editor, so neither depends on an
    // ehr_lookups value list being populated.
    private static final String UNCATEGORIZED_OBS_TYPE = "Mass";
    private static final String BEHAVIOR_OBS_TYPE = "General Behavior Observation";

    @Test
    public void testObservationTypeDerivedFromCategory()
    {
        String animalId = obsTypeAnimalId;

        // The Observations form offers every observation type, so it cannot set the observation's type up
        // front; the trigger script derives it from the selected type's category. A type categorized as
        // Behavior must be stored as a Behavior observation and everything else as Clinical, otherwise the
        // entry drops out of the behavior views (study.behaviorObservations filters on type = 'Behavior').
        log("Entering an uncategorized and a Behavior-categorized observation type on the Observations form");
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Observations"));

        Ext4GridRef observations = _helper.getExt4GridForFormSection("Observations");
        addObservationRow(observations, animalId, UNCATEGORIZED_OBS_TYPE, "3 cm mass on left arm");
        addObservationRow(observations, animalId, BEHAVIOR_OBS_TYPE, "Pacing observed");
        submitForm("Submit Final", "Finalize");

        Map<String, String> typeByCategory = new HashMap<>();
        for (Map<String, Object> row : getClinicalObservations(animalId))
            typeByCategory.put(String.valueOf(row.get("category")), String.valueOf(row.get("type")));

        Assert.assertEquals("Expected exactly the two entered observations for " + animalId,
                Set.of(UNCATEGORIZED_OBS_TYPE, BEHAVIOR_OBS_TYPE), typeByCategory.keySet());
        Assert.assertEquals("An uncategorized observation type should be stored as a Clinical observation",
                "Clinical", typeByCategory.get(UNCATEGORIZED_OBS_TYPE));
        Assert.assertEquals("A Behavior-categorized observation type should be stored as a Behavior observation",
                "Behavior", typeByCategory.get(BEHAVIOR_OBS_TYPE));
    }

    // Appends a row to an Observations grid and fills in the fields the trigger script needs to accept it: an
    // animal, an observation type (the grid's "category"), and an Observation/Score plus remark, since an entry
    // with neither raises a WARN that would disable Submit Final. The row index is read back from the grid
    // rather than assumed, so this works whether or not the form starts with rows of its own.
    private void addObservationRow(Ext4GridRef observations, String animalId, String category, String observation)
    {
        _helper.addRecordToGrid(observations);
        int row = observations.getRowCount();
        observations.setGridCell(row, "Id", animalId);
        observations.setGridCell(row, "category", category);
        observations.setGridCell(row, "observation", observation);
        observations.setGridCellJS(row, "remark", "remark for " + category);
    }

    @Test
    public void testObservationBulkEdit()
    {
        log("Verifying the bulk edit Observation/Score editor follows the selected Category");
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Bulk Clinical Entry"));

        Ext4GridRef observations = _helper.getExt4GridForFormSection("Observations");
        _helper.addRecordToGrid(observations);
        _helper.addRecordToGrid(observations);
        int rowCount = observations.getRowCount();

        observations.clickTbarButton("Select All");
        observations.waitForSelected(rowCount);

        Locator.XPathLocator bulkEditWindow = _helper.openBulkEdit(observations);

        log("Selecting a Category whose observation editor is a lookup combo");
        _helper.toggleBulkEditExactField("Category");
        Ext4ComboRef categoryField = _ext4Helper.queryOne("window field[name=category]", Ext4ComboRef.class);
        Assert.assertNotNull("Category field not found in Bulk Edit window", categoryField);
        categoryField.waitForStoreLoad();
        categoryField.setComboByDisplayValue("Appetite");
        waitForObservationBulkEditFieldXtype("ehr-simplecombo", "Appetite");

        log("Enabling the rebuilt Observation/Score field and selecting an Appetite-specific value");
        _helper.toggleBulkEditExactField("Observation/Score");
        Ext4ComboRef observationCombo = new Ext4ComboRef(getObservationBulkEditField(), this);
        observationCombo.waitForStoreLoad();
        observationCombo.setComboByDisplayValue("Normal to low");
        Assert.assertEquals("Observation/Score value was not set from the Appetite lookup", "Normal to low", observationCombo.getValue());

        log("Switching to a Category whose observation editor is free text");
        categoryField.setComboByDisplayValue("Mass");
        waitForObservationBulkEditFieldXtype("textfield", "Mass");

        Ext4FieldRef observationField = getObservationBulkEditField();
        Assert.assertFalse("Observation/Score field should remain enabled across Category changes", observationField.isDisabled());
        Object staleValue = observationField.getValue();
        Assert.assertTrue("Observation/Score value should be cleared when the Category changes, but was: " + staleValue,
                staleValue == null || "".equals(staleValue));

        String observationText = "3 cm mass on left arm";
        observationField.setValue(observationText);

        waitAndClick(bulkEditWindow.append(Ext4Helper.Locators.ext4Button("Submit")));
        Window<?> msgWindow = new Window.WindowFinder(getDriver()).withTitle("Set Values").waitFor();
        msgWindow.clickButton("Yes", 0);
        waitForElementToDisappear(bulkEditWindow);

        log("Verifying the bulk edit values were applied to every selected row");
        for (int row = 1; row <= rowCount; row++)
        {
            Assert.assertEquals("Category was not bulk-set on row " + row, "Mass", observations.getFieldValue(row, "category"));
            Assert.assertEquals("Observation was not bulk-set on row " + row, observationText, observations.getFieldValue(row, "observation"));
        }

        _helper.discardForm();
    }

    private Ext4FieldRef getObservationBulkEditField()
    {
        return _ext4Helper.queryOne("window field[name=observation]", Ext4FieldRef.class);
    }

    private void waitForObservationBulkEditFieldXtype(String xtype, String category)
    {
        waitFor(() -> {
            Ext4FieldRef field = getObservationBulkEditField();
            return field != null && xtype.equals(field.getEval("xtype"));
        }, "Observation/Score editor was not rebuilt as '" + xtype + "' for the '" + category + "' category", WAIT_FOR_JAVASCRIPT);
    }

    @Override
    @Test
    public void testQuickSearch()
    {
        //TODO: Implement this test once Quick Search is customized for NIRC
    }

    @Test
    public void testPerformedByResolvesInactiveUser() throws Exception
    {
        _userHelper.deleteUsers(false, NIRC_INACTIVE_PERFORMER);
        createUser(NIRC_INACTIVE_PERFORMER, "EHR Basic Submitters", null);
        int performerId = _userHelper.getUserIdStrict(NIRC_INACTIVE_PERFORMER);

        provisionTestSubject(performedByAnimalId, CAGES[2], new Date());
        getApiHelper().deleteAllRecords("study", "Weight", new Filter("Id", performedByAnimalId));
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "Weight", "lsid",
                new String[]{"Id", "date", "weight", "QCStateLabel", "performedby"},
                new Object[][]{{performedByAnimalId, new Date(), 10.5, EHRQCState.COMPLETED.label, performerId}}), getExtraContext());

        Object displayName = getWeightPerformedByDisplayName();
        Assert.assertNotNull("Performed By did not resolve for an active user", displayName);

        _userHelper.deactivateUsers(performerId);
        assertEquals("Performed By did not resolve after the user was deactivated", displayName, getWeightPerformedByDisplayName());

        _userHelper.deleteUsers(false, NIRC_INACTIVE_PERFORMER);
    }

    private @Nullable Object getWeightPerformedByDisplayName()
    {
        List<Map<String, Object>> rows = executeSelectRowCommand("study", "Weight", ContainerFilter.Current, "/" + getContainerPath(),
                List.of(new Filter("Id", performedByAnimalId)), List.of("performedby/DisplayName")).getRows();
        assertEquals("Weight rows for " + performedByAnimalId, 1, rows.size());
        return rows.getFirst().get("performedby/DisplayName");
    }

    public void addUsersAndPermissions()
    {
        //create animal care basic submitter user (ex. this user can 'Submit Death' in Death/Necropsy)
        createUser(NIRC_BASIC_SUBMITTER, "EHR Basic Submitters", null);

        //create a vet tech user with 'EHR Basic Submitters' group (ex. this user can 'Submit Necropsy for Review' in Death/Necropsy)
        createUser(NIRC_BASIC_SUBMITTER_VET_TECH, "EHR Basic Submitters", "EHR Veterinarian Technician");

        //create a vet tech user with 'EHR Full Updaters' group (ex. this user can 'Submit for Review' and 'Submit Final' in cases)
        createUser(NIRC_FULL_SUBMITTER_VET_TECH, "EHR Full Updaters", "EHR Veterinarian Technician");

        //create a vet user with 'EHR Full Updaters' group (ex. this user can 'Submit Final' in Death/Necropsy)
        createUser(NIRC_FULL_SUBMITTER_VET, "EHR Full Updaters", "EHR Veterinarian");

        _permissionsHelper.setPermissions(FULL_UPDATER.getGroup(), "EHR Clinical Entry");

    }

    public void createSubjectsForDeathForm() throws IOException, CommandException
    {
        goToEHRFolder();
        goToSchemaBrowser();
        log("Creating animals");
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "birth", "lsid",
                new String[]{"Id", "Date", "gender", "QCStateLabel", "performedby"},
                new Object[][]{
                        {aliveAnimalId, LocalDateTime.now().minusDays(30), "f", "Completed", 1004},
                        {deadAnimalId, LocalDateTime.now().minusDays(30), "m", "Completed", 1004},
                        {departedAnimalId, LocalDateTime.now().minusDays(30), "m", "Completed", 1004},
                }
        ), getExtraContext());

        log("Inserting rows in assignments, protocolAssignment and housing");
        InsertRowsCommand protocol = new InsertRowsCommand("study", "protocolAssignment");
        protocol.addRow(Map.of("Id", aliveAnimalId, "date", LocalDateTime.now().minusDays(10), "protocol", "protocol101", "QCStateLabel", "Completed", "performedby", 1004));
        protocol.execute(getApiHelper().getConnection(), getContainerPath());

        InsertRowsCommand project = new InsertRowsCommand("study", "assignment");
        project.addRow(Map.of("Id", aliveAnimalId, "date", LocalDateTime.now().minusDays(10), "project", "640991", "QCStateLabel", "Completed", "performedby", 1004));
        project.execute(getApiHelper().getConnection(), getContainerPath());

        InsertRowsCommand housing = new InsertRowsCommand("study", "housing");
        housing.addRow(Map.of("Id", aliveAnimalId, "date", LocalDateTime.now().minusDays(10), "cage", "C4", "QCStateLabel", "Completed", "performedby", 1004));
        housing.execute(getApiHelper().getConnection(), getContainerPath());

        log("Marking an animal dead");
        InsertRowsCommand deaths = new InsertRowsCommand("study", "deaths");
        deaths.addRow(Map.of("Id", deadAnimalId, "date", LocalDateTime.now().minusDays(10), "reason", "4", "performedby", 1004));
        deaths.execute(getApiHelper().getConnection(), getContainerPath());

        log("Marking an animal departed");
        InsertRowsCommand departure = new InsertRowsCommand("study", "departure");
        departure.addRow(Map.of("Id", departedAnimalId, "date", LocalDateTime.now().minusDays(1), "destination", "Oregon NPRC", "performedby", 1004));
        departure.execute(getApiHelper().getConnection(), getContainerPath());
    }

    private void createUser(String userEmail, String groupName, @Nullable String roleClass)
    {
        _userHelper.createUser(userEmail, false);
        goToEHRFolder();
        if (roleClass != null)
            _permissionsHelper.setUserPermissions(userEmail, roleClass);
        _permissionsHelper.addUserToProjGroup(userEmail, getProjectName(), groupName);
    }

    @Test
    public void testDeathNecropsyForm() throws IOException, CommandException
    {
        enableNotification("org.labkey.nirc_ehr.notification.NIRCDeathNotification");
        createSubjectsForDeathForm();

        log("Go to EHR page > Enter Data > Death/Necropsy");
        impersonate(NIRC_BASIC_SUBMITTER);
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Death/Necropsy"));

        waitForElement(Locator.name("Id"));
        setFormElement(Locator.name("Id"), departedAnimalId);
        waitForText("Id: ERROR: Animal is not at the center.");

        setFormElement(Locator.name("Id"), aliveAnimalId);
        _ext4Helper.selectComboBoxItem("Disposition:", "Euthaniasia (project)");
        waitForElement(Locator.name("deathWeight"));
        setFormElement(Locator.name("deathWeight"), "23");
        Assert.assertFalse(isElementPresent(Locator.linkWithText("Submit Necropsy for Review")));
        Assert.assertFalse(isElementPresent(Locator.linkWithText("Submit Final")));
        submitForm("Submit Death", "Confirm");
        stopImpersonating();

        log("Trigger notifications");
        goToEHRFolder();
        NotificationAdminPage adminPage = NotificationAdminPage.beginAt(this);
        adminPage.clickManuallyTriggerEmail("NIRC Death Notification");

        goToModule("Dumbster");
        EmailRecordTable notifications = new EmailRecordTable(this);
        waitForTextWithRefresh(WAIT_FOR_PAGE + WAIT_FOR_JAVASCRIPT, "Death Notification: " + aliveAnimalId); //wait for more than a min
        notifications.getMessage("Death Notification: " + aliveAnimalId).getBody().
                contains("Animal '" + aliveAnimalId + "' has been declared dead on '" + LocalDateTime.now().format(_dateFormat) + "'.");
        notifications.clickMessage(notifications.getMessageWithSubjectContaining("Death Notification: " + aliveAnimalId));
        String url = Locator.linkWithText("Click here to record Necropsy").findElement(notifications).getAttribute("href");

        log("Entering Necropsy");
        impersonate(NIRC_BASIC_SUBMITTER_VET_TECH);
        beginAt(url);
        _helper.getExt4GridForFormSection("Necropsy");
        waitForElement(Ext4Helper.Locators.ext4Button("Submit Necropsy for Review"), WAIT_FOR_PAGE);
        waitForElement(Ext4Helper.Locators.formItemWithLabel("Performed By:"), WAIT_FOR_PAGE);
        scrollIntoView(Locator.name("accessionNumber"));
        _ext4Helper.selectComboBoxItem("Physical Condition:", "Excellent");
        _ext4Helper.selectComboBoxItem("Condition of Specimen:", "Fresh");
        sleep(1000);
        Ext4FieldRef accessionNumber = _helper.getExt4FieldForFormSection("Necropsy", "Accession Number");
        accessionNumber.setValue("123");
        waitFor(() -> "123".equals(accessionNumber.getValue()), WAIT_FOR_JAVASCRIPT);
        scrollIntoView(Locator.name("diagnosis"));
        Ext4FieldRef identification = _helper.getExt4FieldForFormSection("Necropsy", "Name/State/License no. (quarantine only)");
        identification.setValue("Extra information");
        waitFor(() -> "Extra information".equals(identification.getValue()), WAIT_FOR_JAVASCRIPT);
        Ext4FieldRef grossAbnormalities = _helper.getExt4FieldForFormSection("Necropsy", "Gross Abnormalities");
        grossAbnormalities.setValue("Extra leg");
        waitFor(() -> "Extra leg".equals(grossAbnormalities.getValue()), WAIT_FOR_JAVASCRIPT);
        Ext4FieldRef diagnosis = _helper.getExt4FieldForFormSection("Necropsy", "Diagnosis");
        diagnosis.setValue("Dead");
        waitFor(() -> "Dead".equals(diagnosis.getValue()), WAIT_FOR_JAVASCRIPT);
        _ext4Helper.selectComboBoxItem("Performed By:", NIRC_BASIC_SUBMITTER_NAME);

        log("Entering Tissue Disposition");
        Ext4GridRef tissueDisposition = _helper.getExt4GridForFormSection("Tissue Disposition");
        _helper.addRecordToGrid(tissueDisposition);
        tissueDisposition.setGridCell(1, "necropsyDispositionCode", "Frozen");
        tissueDisposition.setGridCell(1, "necropsyTissue", "Pancreas");
        waitAndClick(_helper.getDataEntryButton("Submit Necropsy for Review"));

        log("Assigning the reviewer");
        Window<?> submitForReview = new Window<>("Submit For Review", getDriver());

        // Make sure to find the element in submitForReview window.
        waitForElement(Locator.tagWithNameContaining("input", "assignedTo"));
        click(Locator.tagWithNameContaining("input", "assignedTo"));
        WebElement assignedToElement = Locator.tagWithNameContaining("input", "assignedTo").findWhenNeeded(submitForReview);
        setFormElement(assignedToElement, _userHelper.getDisplayNameForEmail(NIRC_FULL_SUBMITTER_VET));
        click(Locator.tagWithNameContaining("input", "assignedTo"));

        // Entering the text leaves the selection list visible, send 'Enter' to remove it.
        assignedToElement.sendKeys(Keys.ENTER);

        // The 'button' is actually a link tag.
        WebElement submitButton = Locator.tagWithText("a", "Submit").findWhenNeeded(submitForReview);
        scrollIntoView(submitButton);
        doAndWaitForPageToLoad(submitButton::click);

        stopImpersonating();

        log("Verify rows were inserted in appropriate datasets");
        goToEHRFolder();
        verifyRowCreated("study", "necropsy", aliveAnimalId, 1);
        verifyRowCreated("study", "grossPathology", aliveAnimalId, 9);
        verifyRowCreated("study", "tissueDisposition", aliveAnimalId, 1);

        goToEHRFolder();
        impersonate(NIRC_FULL_SUBMITTER_VET);
        EnterDataPage enterDataPage = EnterDataPage.beginAt(this, getContainerPath());
        enterDataPage.clickAllTasksTab();
        waitAndClick(Locator.linkWithText("Death/Necropsy"));
        switchToWindow(1);
        submitForm("Submit Final", "Finalize");
        switchToMainWindow();
        stopImpersonating();

        log("Verify rows were inserted in appropriate datasets");
        goToEHRFolder();
        verifyRowCreated("study", "weight", aliveAnimalId, 1);

        log("Verify animal is marked as dead");
        AnimalHistoryPage<?> historyPage = AnimalHistoryPage.beginAt(this);
        historyPage.searchSingleAnimal(aliveAnimalId);
        waitForText(WAIT_FOR_PAGE, "Dead");
        waitForText("23 kg"); //checking latest weight is updated.

        goToSchemaBrowser();
        DataRegionTable table = viewQueryData("study", "housing");
        table.setFilter("Id", "Equals", aliveAnimalId);
        Assert.assertTrue("End date is not updated for study.housing", table.getDataAsText(0, "endDate").contains(LocalDateTime.now().format(_dateFormat)));

        log("Verify end date in study.assignment");
        goToSchemaBrowser();
        table = viewQueryData("study", "assignment");
        table.setFilter("Id", "Equals", aliveAnimalId);
        Assert.assertTrue("End date is not updated for study.assignment", table.getDataAsText(0, "endDate").contains(LocalDateTime.now().format(_dateFormat)));

        log("Verify end date in study.protocolAssignment");
        goToSchemaBrowser();
        table = viewQueryData("study", "protocolAssignment");
        table.setFilter("Id", "Equals", aliveAnimalId);
        Assert.assertTrue("End date is not updated for study.protocolAssignment", table.getDataAsText(0, "endDate").contains(LocalDateTime.now().format(_dateFormat)));

    }

    @Test
    public void testDeathAndDepartureBlockedByReviewRequiredData() throws Exception
    {
        String animalId = "REVREQ1";
        String taskId = UUID.randomUUID().toString();

        goToEHRFolder();

        log("Creating a live animal with a weight record in Review Required state");
        getApiHelper().deleteAllRecords("study", "deaths", new Filter("Id", animalId));
        getApiHelper().deleteAllRecords("study", "departure", new Filter("Id", animalId));
        getApiHelper().deleteAllRecords("study", "weight", new Filter("Id", animalId));
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", animalId));

        String[] demographicsFields = {"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid", "performedby"};
        Object[][] demographicsData = {{animalId, "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004}};
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "demographics", "lsid", demographicsFields, demographicsData), getExtraContext());

        // The weight record carries the same taskid used by the death/departure rows below so the exclusion
        // scenarios can prove that records belonging to the completing record's own task are excluded from
        // the review-required check. Both scenarios are validate-only, so nothing persists between them.
        String[] weightInsertFields = {"Id", "date", "weight", "taskid", FIELD_QCSTATELABEL, "performedby"};
        Object[][] weightInsertData = {{animalId, new Date(), 8.5, taskId, EHRQCState.REVIEW_REQUIRED.label, 1004}};
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "weight", "lsid", weightInsertFields, weightInsertData), getExtraContext());

        String[] deathFields = {"Id", "date", "reason", "deathWeight", "taskid", FIELD_QCSTATELABEL, FIELD_OBJECTID, FIELD_LSID, "_recordid", "performedby"};
        verifyCompletionBlockedByReviewRequired("deaths", "Death", deathFields,
                new Object[]{animalId, new Date(), "4", 8.5, null, EHRQCState.COMPLETED.label, null, null, "recordID", 1004},
                new Object[]{animalId, new Date(), "4", 8.5, taskId, EHRQCState.COMPLETED.label, null, null, "recordID", 1004});

        String[] departureFields = {"Id", "date", "destination", "taskid", FIELD_QCSTATELABEL, FIELD_OBJECTID, FIELD_LSID, "_recordid", "performedby"};
        verifyCompletionBlockedByReviewRequired("departure", "Departure", departureFields,
                new Object[]{animalId, new Date(), "Oregon NPRC", null, EHRQCState.COMPLETED.label, null, null, "recordID", 1004},
                new Object[]{animalId, new Date(), "Oregon NPRC", taskId, EHRQCState.COMPLETED.label, null, null, "recordID", 1004});
    }

    // Asserts that completing a record (death, departure) is blocked while other data for the animal is in
    // Review Required state, and that a record whose taskid matches the review-required data is NOT blocked
    // (its records move to Completed in the same save). rowWithoutTaskId/rowWithTaskId differ only in taskid.
    private void verifyCompletionBlockedByReviewRequired(String queryName, String recordNoun, String[] fields, Object[] rowWithoutTaskId, Object[] rowWithTaskId)
    {
        // testValidationMessage defaults extraContext.targetQC to 'In Progress', and the global targetQC always
        // overrides row-level QCStateLabel (see ehr/security.js normalizeQCState), so it must be forced to
        // 'Completed' for the trigger to see a completing record.
        Map<String, Object> completedTargetQC = Map.of("targetQC", EHRQCState.COMPLETED.label);

        log("Completing a " + queryName + " record while other data is in Review Required state should be blocked");
        Map<String, List<String>> expected = new HashMap<>();
        expected.put("Id", Collections.singletonList("ERROR: " + recordNoun + " record cannot be completed. There is still data in Review Required state for this animal in the following dataset(s): Weight"));
        getApiHelper().testValidationMessage(DATA_ADMIN.getEmail(), "study", queryName, fields, new Object[][]{rowWithoutTaskId}, expected, completedTargetQC);

        log("Review Required records on the " + queryName + " record's own task should not block completion");
        getApiHelper().testValidationMessage(DATA_ADMIN.getEmail(), "study", queryName, fields, new Object[][]{rowWithTaskId}, new HashMap<>(), completedTargetQC);
    }

    @Test
    public void testClinicalCasesWorkflow()
    {
        String animalId = "8377984";

        //Go to NIRC/EHR main page
        goToEHRFolder();

        //Impersonate as NIRC_FULL_SUBMITTER_VET_TECH
        impersonate(NIRC_FULL_SUBMITTER_VET_TECH);

        //Navigate to Enter Data > Clinical Cases
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Clinical Cases"));

        //Fill out Clinical Case section with Id, Date, Open Remark
        Ext4FieldRef problem = _helper.getExt4FieldForFormSection("Clinical Case", "Problem Area");
        problem.clickTrigger();
        problem.setValue("Circulatory abnormality");
        click(Locator.textarea("openRemark"));
        setFormElement(Locator.textarea("openRemark"), "Clinical Case WorkFlow - Test");
        click(Locator.textarea("plan"));
        setFormElement(Locator.textarea("plan"), "Case plan");
        waitForElement(Locator.name("Id"));
        click(Locator.name("Id"));
        setFormElement(Locator.name("Id"), animalId);
        _helper.getExt4FieldForFormSection("Clinical Case", "Open Date").setValue(LocalDateTime.now().minusDays(1).format(_dateFormat));
        Assert.assertEquals("Performed by is incorrect ", "vet tech fs", getFormElement(Locator.name("performedby")));

        //Fill out Clinical Remarks section with Date, Remark
        scrollIntoView(Locator.textarea("remark"));
        _helper.getExt4FieldForFormSection("Clinical Remarks", "Date").setValue(LocalDateTime.now().minusDays(2).format(_dateFormat));
        _helper.setDataEntryField("remark", "Clinical Remarks - Test");
        if (null == _helper.getExt4FieldForFormSection("Clinical Remarks", "Remark").getValue())
            _helper.setDataEntryField("remark", "Clinical Remarks - Test");
        waitForValidationToClear("Remark: WARN: Must enter at least one comment");

        Ext4GridRef weight = _helper.getExt4GridForFormSection("Weights");
        _helper.addRecordToGrid(weight);
        weight.setGridCellJS(1, "date", LocalDateTime.now().minusDays(1).format(_dateFormat));
        weight.setGridCell(1, "weight", "6.000");

        log("Adding Medications/Treatments Orders");
        Ext4GridRef orderGrid = _helper.getExt4GridForFormSection("Medications/Treatments Orders");
        _helper.addRecordToGrid(orderGrid);
        orderGrid.setGridCell(1, "date", LocalDateTime.now().minusDays(2).format(_dateFormat));
        orderGrid.clickDownArrowOnGrid(1, "code");
        orderGrid.setGridCell(1, "code", "Diazepam");
        orderGrid.clickDownArrowOnGrid(1, "frequency");
        orderGrid.setGridCell(1, "frequency", "QID");
        orderGrid.clickDownArrowOnGrid(1, "route");
        orderGrid.setGridCell(1, "route", "IVAG");
        orderGrid.completeEdit();

        Locator.XPathLocator bulkEditWindow = _helper.openBulkEdit(orderGrid);
        _helper.toggleBulkEditExactField("Ordered By");
        _ext4Helper.selectComboBoxItem(Ext4Helper.Locators.formItemWithLabelContaining("Ordered By:"), NIRC_VET_NAME);
        waitAndClick(bulkEditWindow.append(Ext4Helper.Locators.ext4Button("Submit")));

        Window<?> msgWindow = new Window.WindowFinder(this.getDriver()).withTitle("Set Values").waitFor();
        msgWindow.clickButton("Yes", 0);

        submitForm("Submit Final", "Finalize Form");

        log("Completing today's Medication Schedule");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Today's Medication/Treatment Schedule"));
        AnimalHistoryPage<?> animalHistoryPage = new AnimalHistoryPage<>(getDriver());
        DataRegionTable scheduleTable = animalHistoryPage.getActiveReportDataRegion();
        // The schedule covers every living animal in the folder, so any other test's active order lands here too
        scheduleTable.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Incorrect number of rows", 4, scheduleTable.getDataRowCount());
        scheduleTable.link(0, "treatmentRecord").click();
        switchToWindow(1);

        waitForText("Diazepam");
        waitForText(animalId);
        waitForValidationToClear("Id is required");
        _helper.getExt4GridForFormSection("Medications/Treatments Given");
        submitForm("Submit Final", "Finalize");
        stopImpersonating();

        //Go to NIRC/EHR main page
        goToEHRFolder();
        impersonate(NIRC_FULL_SUBMITTER_VET);

        //Go to 'Active Clinical Cases'
        clickAndWait(Locator.linkWithText("Active Clinical Cases"));

        //Click on 'Case Update' link
        AnimalHistoryPage<?> historyPage = new AnimalHistoryPage<>(getDriver());
        DataRegionTable activeClinicalCases = historyPage.getActiveReportDataRegion();
        // Other tests leave their cases open, so row 0 is this animal's case only once the report is scoped to it
        activeClinicalCases.setFilter("Id", "Equals", animalId);
        activeClinicalCases.link(0, "caseCheck").click();
        switchToWindow(2);

        //Fill out Close Date
        waitForText(animalId);
        waitForValidationToClear("Id is required");
        _helper.setDataEntryField("s", "Closing the case");
        waitForValidationToClear("Subjective: WARN: Must enter at least one comment");

        waitForElement(Ext4Helper.Locators.ext4Button("Edit"));
        Ext4Helper.Locators.ext4Button("Edit").findElement(getDriver()).click();
        Ext4FieldRef enddateField = _helper.getExt4FieldForFormSection("Clinical Case", "Close Date");
        if (!enddateField.isVisible())
            Ext4Helper.Locators.ext4Button("Edit").findElement(getDriver()).click(); //click again
        enddateField.setValue(LocalDateTime.now().minusDays(1).format(_dateFormat));

        // Verify close remark required
        waitForText("Close remark required when closing a case.");
        _helper.setDataEntryField("closeRemark", "Case closed.");

        //'Submit Final'
        submitForm("Submit Final", "Finalize Form");

        //Go to NIRC/EHR main page
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Clinical Cases"));

        //Verify that the case is no longer present/is closed
        historyPage = new AnimalHistoryPage<>(getDriver());
        activeClinicalCases = historyPage.getActiveReportDataRegion();
        activeClinicalCases.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("No active cases", 0, activeClinicalCases.getDataRowCount());
        stopImpersonating();
    }

    @Override
    @Test
    public void testCalculatedAgeColumns()
    {
        String subjectId = "TEST6390238";

        beginAt(String.format("%s/query-executeQuery.view?schemaName=study&query.queryName=Weight&query.Id~contains=%s", getContainerPath(), subjectId));
        _customizeViewsHelper.openCustomizeViewPanel();
        _customizeViewsHelper.addColumn("ageAtTime/AgeAtTime");
        _customizeViewsHelper.addColumn("ageAtTime/AgeAtTimeYearsRounded");
        _customizeViewsHelper.addColumn("ageAtTime/AgeAtTimeMonths");
        _customizeViewsHelper.applyCustomView();

        DataRegionTable table = new DataRegionTable("query", this);
        int columnCount = table.getColumnCount();
        List<String> row = table.getRowDataAsText(0);
        assertEquals("Calculated ages are incorrect", Arrays.asList("4.8", "4.0", "58.0"), row.subList(columnCount - 3, columnCount));
    }

    @Test
    public void testLookupPage() throws Exception
    {
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Manage Lookup Tables"));

        EHRLookupPage ehrLookupPage = new EHRLookupPage(this);
        QueryGrid grid = ehrLookupPage.getQueryGrid();
        checker().verifyEquals("Missing look up tables", countLines(FileUtil.appendPath(TestFileUtils.getLabKeyRoot(), org.labkey.api.util.Path.parse(getModulePath() + "/resources/data/editable_lookups.tsv"))) - 1, grid.getRecordCount());

        clickAndWait(Locator.linkWithText("Age Class"));
        checker().verifyEquals("Navigated to incorrect schema", "ehr_lookups", getUrlParam("schemaName"));
        checker().verifyEquals("Navigated to incorrect query", "ageclass", getUrlParam("query.queryName"));
    }

    @Test
    public void testBehavioralCases()
    {
        String animalId1 = "56789";
        String animalId2 = "44444";
        String drug1 = "Aluminum Hydroxide";

        log("Adding behavioral case for " + animalId1);
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Behavioral Cases"));
        waitForText("The field: Id is required");
        Ext4FieldRef problem = _helper.getExt4FieldForFormSection("Behavior Case", "Problem Area");
        problem.clickTrigger();
        problem.setValue("Behavioral");
        _helper.setDataEntryField("problemCategory", "Behavioral");
        _helper.setDataEntryField("remark", "Behavioral case remarks");
        _helper.getExt4FieldForFormSection("Behavior Case", "Open Date").setValue(LocalDateTime.now().minusDays(1).format(_dateFormat));
        setFormElement(Locator.name("Id"), animalId1);

        log("Adding Observations for " + animalId1);
        Ext4GridRef observationOrder = _helper.getExt4GridForFormSection("Observation Orders");
        _helper.addRecordToGrid(observationOrder);
        observationOrder.setGridCellJS(1, "date", LocalDateTime.now().minusDays(1).format(_dateFormat));
        observationOrder.setGridCell(1, "category", "Abnormal Behaviors");
        observationOrder.setGridCell(1, "frequency", "Alternating Days");

        log("Adding Medications/Treatments Orders for " + animalId1);
        Ext4GridRef treatmentOrder = _helper.getExt4GridForFormSection("Medications/Treatments Orders");
        _helper.addRecordToGrid(treatmentOrder);
        treatmentOrder.setGridCellJS(1, "date", LocalDateTime.now().minusDays(1).format(_dateFormat));

        treatmentOrder.clickDownArrowOnGrid(1, "code");
        Locator drugLoc = Locator.tag("ul").append(Locator.tagContainingText("li", drug1));
        shortWait().until(ExpectedConditions.visibilityOfElementLocated(drugLoc));
        drugLoc.findElement(getDriver()).click();
        treatmentOrder.completeEdit();

        treatmentOrder.setGridCell(1, "frequency", "QID");
        treatmentOrder.setGridCell(1, "route", "IV");
        treatmentOrder.setGridCell(1, "orderedby", NIRC_VET_NAME);
        submitForm("Submit Final", "Finalize");

        log("Adding behavioral case 31 days old for " + animalId2);
        gotoEnterData();
        waitAndClickAndWait(Locator.linkWithText("Behavioral Cases"));
        waitForText("The field: Id is required");

        // Set case problem
        problem = _helper.getExt4FieldForFormSection("Behavior Case", "Problem Area");
        problem.clickTrigger();
        problem.setValue("Behavioral");

        _helper.setDataEntryField("remark", "Behavioral case remarks ");
        _helper.getExt4FieldForFormSection("Behavior Case", "Open Date").setValue(LocalDateTime.now().minusDays(31).format(_dateFormat));
        setFormElement(Locator.name("Id"), animalId2);

        log("Adding Observations for " + animalId2);
        observationOrder = _helper.getExt4GridForFormSection("Observation Orders");
        _helper.addRecordToGrid(observationOrder);
        observationOrder.setGridCellJS(1, "date", LocalDateTime.now().minusDays(31).format(_dateFormat));
        observationOrder.setGridCell(1, "category", "Abnormal Behaviors");
        observationOrder.setGridCell(1, "frequency", "SID");
        submitForm("Submit Final", "Finalize");

        log("Verify reports and schedule");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Behavior Cases"));
        AnimalHistoryPage<?> animalHistoryPage = new AnimalHistoryPage<>(getDriver());
        DataRegionTable activeCase = animalHistoryPage.getActiveReportDataRegion();
        Assert.assertEquals("Behavioral case did not get created", 2, activeCase.getDataRowCount());

        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Behavior Medication Orders"));
        animalHistoryPage = new AnimalHistoryPage<>(getDriver());
        DataRegionTable medicationOrderTable = animalHistoryPage.getActiveReportDataRegion();
        // The report lists every active Behavior order in the folder, not just this case's
        medicationOrderTable.setFilter("Id", "Equals", animalId1);
        Assert.assertEquals("Medication order was not created for the behavioral case", 1, medicationOrderTable.getDataRowCount());
        Assert.assertEquals("Incorrect medication order", Arrays.asList(animalId1, drug1, "QID", "IV", NIRC_VET_NAME),
                medicationOrderTable.getRowDataAsText(0, "Id", "code", "frequency", "route", "orderedby"));

        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Behavior Observation Orders"));
        new AnimalHistoryPage<>(getDriver());
        DataRegionTable observationOrderTable = animalHistoryPage.getActiveReportDataRegion();
        Assert.assertEquals("Observation order was not created for the behavioral case", 2, observationOrderTable.getDataRowCount());
        observationOrderTable.setFilter("Id", "Equals", animalId1);
        Assert.assertEquals("Incorrect observation order", Arrays.asList(animalId1, "Abnormal Behaviors", "Alternating Days"),
                observationOrderTable.getRowDataAsText(0, "Id", "category", "frequency"));

        log("Navigating to Today's Medication/Treatment Schedule");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Today's Medication/Treatment Schedule"));
        animalHistoryPage = new AnimalHistoryPage<>(getDriver());
        DataRegionTable medicationSchedule = animalHistoryPage.getActiveReportDataRegion();
        medicationSchedule.setFilter("code", "Equals", drug1);

        medicationSchedule.link(0, "treatmentRecord").click();
        switchToWindow(1);
        submitForm("Submit Final", "Finalize");

        log("Navigating to Incomplete Past Observations.");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Incomplete Past Observations"));
        animalHistoryPage = new AnimalHistoryPage<>(getDriver());
        Assert.assertEquals("Incorrect rows in Incomplete Past Observations.", 31, animalHistoryPage.getActiveReportDataRegion().getDataRowCount());

        log("Verifying Close case");
        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Behavior Cases"));
        animalHistoryPage = new AnimalHistoryPage<>(getDriver());
        activeCase = animalHistoryPage.getActiveReportDataRegion();
        activeCase.setFilter("Id", "Equals", animalId1);
        activeCase.link(0, "caseCheck").click();
        switchToWindow(2);

        waitForText(animalId1);
        waitForValidationToClear("Id is required");
        _helper.setDataEntryField("remark", "Closing the case");
        waitForValidationToClear("Subjective: WARN: Must enter at least one comment");
        waitAndClick(Ext4Helper.Locators.ext4Button("Edit"));

        // Verify close remark required
        _helper.getExt4FieldForFormSection("Behavior Case", "Close Date").setValue(LocalDateTime.now().format(_dateFormat));
        waitForText("Close remark required when closing a case.");
        _helper.setDataEntryField("closeRemark", "Case closed.");

        submitForm("Submit Final", "Finalize");

        goToEHRFolder();
        waitAndClickAndWait(Locator.linkWithText("Active Behavior Cases"));
        animalHistoryPage = new AnimalHistoryPage<>(getDriver());
        activeCase = animalHistoryPage.getActiveReportDataRegion();
        Assert.assertEquals("Case was not closed", 1, activeCase.getDataRowCount());
    }

    // Verifies the URL rendered by the treatment link display column on both tables that carry it. The category to
    // form type routing, the treatmentid parameter name and the return report are all configuration declared in
    // NIRC_EHRCustomizer, so a typo there is otherwise invisible until a user clicks the link. The presence of
    // scheduledDate is what separates the two tables: the schedule's date is the slot being recorded, while a
    // treatment order's date is the order's start date, so passing it would make every recording against an order
    // look like the first one.
    @Test
    public void testTreatmentRecordLinks() throws Exception
    {
        String animalId = "TRTLINK1";
        String behaviorCaseId = UUID.randomUUID().toString();
        String clinicalCaseId = UUID.randomUUID().toString();

        // objectids are supplied rather than server-generated so each rendered link can be matched back to the order
        // it came from without depending on grid row order.
        String behaviorWithCase = UUID.randomUUID().toString();
        String behaviorNoCase = UUID.randomUUID().toString();
        String clinicalWithCase = UUID.randomUUID().toString();
        String surgicalNoCase = UUID.randomUUID().toString();

        String orderStart = LocalDateTime.now().minusDays(1).format(_dateFormat);
        String today = LocalDateTime.now().format(_dateFormat);

        goToEHRFolder();

        log("Creating a live animal with one active treatment order per routing case being verified");
        getApiHelper().deleteAllRecords("study", "treatment_order", new Filter("Id", animalId));
        getApiHelper().deleteAllRecords("study", "demographics", new Filter("Id", animalId));

        String[] demographicsFields = {"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid", "performedby"};
        Object[][] demographicsData = {{animalId, "Rhesus", (new Date()).toString(), getMale(), new Date(), "Alive", UUID.randomUUID().toString(), 1004}};
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "demographics", "lsid", demographicsFields, demographicsData), getExtraContext());

        // SID yields exactly one scheduled slot per order per day, at the 8:00 AM hourofday in
        // treatment_frequency_times, so each order below contributes exactly one row to the schedule.
        // Surgical is included because it has no routing of its own: it must fall through to the same forms as
        // Clinical, proving the fallback is not keyed to the Clinical category.
        String[] orderFields = {"Id", "date", "code", "frequency", "route", "category", "caseid", FIELD_QCSTATELABEL, FIELD_OBJECTID, FIELD_LSID, "_recordid", "performedby"};
        Object[][] orderData = {
                {animalId, orderStart, "NIRC-001", "SID", "IV", "Behavior", behaviorCaseId, EHRQCState.COMPLETED.label, behaviorWithCase, null, "recordID1", 1004},
                {animalId, orderStart, "NIRC-001", "SID", "IV", "Behavior", null, EHRQCState.COMPLETED.label, behaviorNoCase, null, "recordID2", 1004},
                {animalId, orderStart, "NIRC-001", "SID", "IV", "Clinical", clinicalCaseId, EHRQCState.COMPLETED.label, clinicalWithCase, null, "recordID3", 1004},
                {animalId, orderStart, "NIRC-001", "SID", "IV", "Surgical", null, EHRQCState.COMPLETED.label, surgicalNoCase, null, "recordID4", 1004}
        };
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), getApiHelper().prepareInsertCommand("study", "treatment_order", "lsid", orderFields, orderData), getExtraContext());

        log("Verifying the treatment order links, which must not pass a scheduled date");
        beginAt(String.format("%s/query-executeQuery.view?schemaName=study&query.queryName=treatment_order&query.columns=objectid,Id,category,caseid,treatmentRecord&query.Id~eq=%s",
                getContainerPath(), animalId));
        DataRegionTable orderTable = new DataRegionTable("query", this);
        assertEquals("Incorrect number of treatment orders", 4, orderTable.getDataRowCount());

        Map<String, Map<String, String>> orderLinks = readTreatmentLinkParams(orderTable);
        verifyTreatmentLink(orderLinks, behaviorWithCase, "a Behavior order with a case", "Behavioral Rounds", behaviorCaseId, null);
        verifyTreatmentLink(orderLinks, behaviorNoCase, "a Behavior order with no case", "Bulk Behavior Entry", null, null);
        verifyTreatmentLink(orderLinks, clinicalWithCase, "a Clinical order with a case", "Clinical Rounds", clinicalCaseId, null);
        verifyTreatmentLink(orderLinks, surgicalNoCase, "a Surgical order with no case", "medicationTreatment", null, null);

        log("Verifying the treatment schedule links, which must pass the slot's own date as the scheduled date");
        beginAt(String.format("%s/query-executeQuery.view?schemaName=study&query.queryName=treatmentSchedule&query.columns=objectid,Id,category,caseid,date,treatmentRecord&query.Id~eq=%s&query.param.StartDate=%s",
                getContainerPath(), animalId, today));
        DataRegionTable scheduleTable = new DataRegionTable("query", this);
        assertEquals("Incorrect number of scheduled slots", 4, scheduleTable.getDataRowCount());

        String expectedScheduledDate = today + " 08:00";
        Map<String, Map<String, String>> scheduleLinks = readTreatmentLinkParams(scheduleTable);
        verifyTreatmentLink(scheduleLinks, behaviorWithCase, "a Behavior slot with a case", "Behavioral Rounds", behaviorCaseId, expectedScheduledDate);
        verifyTreatmentLink(scheduleLinks, behaviorNoCase, "a Behavior slot with no case", "Bulk Behavior Entry", null, expectedScheduledDate);
        verifyTreatmentLink(scheduleLinks, clinicalWithCase, "a Clinical slot with a case", "Clinical Rounds", clinicalCaseId, expectedScheduledDate);
        verifyTreatmentLink(scheduleLinks, surgicalNoCase, "a Surgical slot with no case", "medicationTreatment", null, expectedScheduledDate);

        checker().screenShotIfNewError("treatmentRecordLinks");

        // The URL assertions above cannot tell a correct form type name from a plausible misspelling, so open the one
        // routing no other test reaches: a Behavior order with no case, which goes to the bulk entry form.
        log("Verifying the Behavior no-case link opens the bulk entry form");
        scheduleTable.link(scheduleRowForOrder(scheduleTable, behaviorNoCase), "treatmentRecord").click();
        switchToWindow(1);
        waitForText("Bulk Behavior Entry");
        waitForText(animalId);
        switchToMainWindow();
    }

    // Maps the URL parameters of each rendered treatmentRecord link, keyed by the objectid of the row it was
    // rendered from.
    private Map<String, Map<String, String>> readTreatmentLinkParams(DataRegionTable table)
    {
        Map<String, Map<String, String>> byOrderId = new HashMap<>();
        for (int row = 0; row < table.getDataRowCount(); row++)
        {
            String href = table.link(row, "treatmentRecord").getAttribute("href");
            Assert.assertNotNull("Treatment link in row " + row + " has no href", href);
            Map<String, String> params = new HashMap<>();
            WebTestHelper.parseUrlQueryString(URI.create(href).getRawQuery())
                    .forEach((key, value) -> params.put(key, value == null ? null : URLDecoder.decode(value, StandardCharsets.UTF_8)));
            byOrderId.put(table.getDataAsText(row, "objectid"), params);
        }
        return byOrderId;
    }

    private int scheduleRowForOrder(DataRegionTable table, String objectid)
    {
        int row = table.getColumnDataAsText("objectid").indexOf(objectid);
        Assert.assertNotEquals("No schedule row for treatment order " + objectid, -1, row);
        return row;
    }

    // expectedCaseId and expectedScheduledDate are null when the parameter must be absent entirely. An empty value is
    // a failure, not a pass: the link is meant to omit the parameter rather than send it blank.
    private void verifyTreatmentLink(Map<String, Map<String, String>> linksByOrderId, String objectid, String scenario,
                                     String expectedFormType, @Nullable String expectedCaseId, @Nullable String expectedScheduledDate)
    {
        Map<String, String> params = linksByOrderId.get(objectid);
        Assert.assertNotNull("No treatment link rendered for " + scenario, params);

        checker().verifyEquals("Incorrect formType for " + scenario, expectedFormType, params.get("formType"));
        checker().verifyEquals("Incorrect caseid for " + scenario, expectedCaseId, params.get("caseid"));
        checker().verifyEquals("Incorrect scheduledDate for " + scenario, expectedScheduledDate, params.get("scheduledDate"));
        checker().verifyEquals("Incorrect treatmentid for " + scenario, objectid, params.get("treatmentid"));
        checker().verifyTrue("returnUrl should return to the medication schedule report for " + scenario + ": " + params.get("returnUrl"),
                params.get("returnUrl") != null && params.get("returnUrl").endsWith("activeReport:clinMedicationSchedule"));
    }

    private int countLines(File file) throws Exception
    {
        try (BufferedReader reader = Readers.getReader(file))
        {
            int count = 0;
            while (reader.readLine() != null)
            {
                count++;
            }
            return count;
        }
    }

    private void verifyRowCreated(String schema, String query, String animalId, int rowCount)
    {
        goToSchemaBrowser();
        DataRegionTable table = viewQueryData(schema, query);
        table.setFilter("Id", "Equals", animalId);
        Assert.assertEquals("Record not created in " + schema + "." + query, rowCount, table.getDataRowCount());
    }

    private void verifyOrchardFileGenerated(String animalId)
    {
        String prefix = "orchardFile";
        final String[] largestTimestamp = {"0"};

        try
        {
            // Use Files.walkFileTree to traverse the directory
            Files.walkFileTree(orchardFileLocation.toPath(), new SimpleFileVisitor<>()
            {
                @Override
                public @NotNull FileVisitResult visitFile(@NotNull Path file, @NotNull BasicFileAttributes attrs)
                {
                    // Check if the file name starts with "orchardFile"
                    if (file.getFileName().toString().startsWith(prefix))
                    {
                        String fileName = file.getFileName().toString();
                        String timestamp = fileName.substring(prefix.length(), fileName.indexOf(".txt"));
                        if (timestamp.compareTo(largestTimestamp[0]) > 0)
                        {
                            largestTimestamp[0] = timestamp;
                        }

                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        catch (IOException e)
        {
            log("Error while traversing the directory: " + e.getMessage());
        }

        if (largestTimestamp[0].equals("0"))
        {
            Assert.fail("Orchard file is not created");
        }

        File orchardFile = new File(orchardFileLocation + "/orchardFile" + largestTimestamp[0] + ".txt");
        waitFor(orchardFile::exists, WAIT_FOR_PAGE);
        Assert.assertTrue("Edited animal is not present in the orchard file",
                TestFileUtils.getFileContents(orchardFile).contains(animalId));
    }

    private void submitForm(String buttonText, String windowTitle)
    {
        waitForFormValidationToClear();
        Locator submitFinalBtn = Locator.linkWithText(buttonText);
        shortWait().until(ExpectedConditions.elementToBeClickable(submitFinalBtn));
        Window<?> msgWindow;
        try
        {
            submitFinalBtn.findElement(getDriver()).click();
            msgWindow = new Window.WindowFinder(this.getDriver()).withTitleContaining(windowTitle).waitFor();
        }
        catch (NoSuchElementException e)
        {
            //retry
            sleep(500);
            submitFinalBtn.findElement(getDriver()).click();
            msgWindow = new Window.WindowFinder(this.getDriver()).withTitleContaining(windowTitle).waitFor();
        }
        msgWindow.clickButton("Yes");
    }

    private void gotoEnterData()
    {
        beginAt(WebTestHelper.buildURL("ehr", getContainerPath(), "enterData.view"));
    }

    private void lockForm()
    {
        Locator.XPathLocator lockBtn = Ext4Helper.Locators.ext4Button("Lock Entry");
        Locator.XPathLocator unlockBtn = Ext4Helper.Locators.ext4Button("Unlock Entry");
        try
        {
            log("Locking the entry");
            waitForElement(lockBtn);
            lockBtn.findElement(getDriver()).click();
            waitForElementToDisappear(lockBtn);
            Assert.assertTrue("Entry did not lock", isElementPresent(unlockBtn));
        }
        catch (NoSuchElementException e)
        {
            log("Form is already unlocked");
        }
    }

    /** Active records an animal should be reported with; an empty list is a missing record. */
    private record DataValidationCase(String id, String status, List<String> protocols, List<String> projects, List<String> cages)
    {
        boolean isReported()
        {
            return "Alive".equals(status) && (protocols.size() != 1 || projects.size() != 1 || cages.size() != 1);
        }
    }

    @Test
    public void testDataValidationNotification() throws Exception
    {
        List<String> protocol = List.of(PROTOCOL_ID);
        List<String> project = List.of(PROTOCOL_PROJECT_ID);
        List<String> cage = List.of(CAGES[0]);
        List<DataValidationCase> cases = List.of(
                new DataValidationCase("DVN0001", "Alive", protocol, project, cage),
                new DataValidationCase("DVN0002", "Alive", List.of(), project, cage),
                new DataValidationCase("DVN0003", "Alive", List.of(PROTOCOL_ID, DUMMY_PROTOCOL), project, cage),
                new DataValidationCase("DVN0004", "Alive", protocol, List.of(), cage),
                new DataValidationCase("DVN0005", "Alive", protocol, List.of(PROTOCOL_PROJECT_ID, PROJECT_ID), cage),
                new DataValidationCase("DVN0006", "Alive", protocol, project, List.of()),
                new DataValidationCase("DVN0007", "Alive", protocol, project, List.of(CAGES[0], CAGES[1])),
                new DataValidationCase("DVN0008", "Dead", List.of(), List.of(), List.of()));
        // project ended yesterday, so it no longer counts; housing ends next month, so it still does
        DataValidationCase endedProject = new DataValidationCase("DVN0009", "Alive", protocol, List.of(), cage);
        List<DataValidationCase> allCases = new ArrayList<>(cases);
        allCases.add(endedProject);
        List<String> ids = allCases.stream().map(DataValidationCase::id).toList();

        DateTimeFormatter dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        LocalDateTime now = LocalDateTime.now();
        String start = dateTime.format(now.minusYears(1));
        String yesterday = dateTime.format(now.minusDays(1));
        String nextMonth = dateTime.format(now.plusMonths(1));

        log("Creating animals with missing and duplicate protocol, project, and housing records");
        Filter idFilter = new Filter("Id", String.join(";", ids), Filter.Operator.IN);
        for (String query : List.of("protocolAssignment", "Assignment", "Housing", "demographics"))
            getApiHelper().deleteAllRecords("study", query, idFilter);

        insertStudyRows("demographics", new String[]{"Id", "Species", "Birth", "Gender", "date", "calculated_status", "objectid", "performedby"},
                allCases.stream().map(c -> new Object[]{c.id(), DATA_VALIDATION_SPECIES_CODE, start, getMale(), start, c.status(), UUID.randomUUID().toString(), 1004})
                        .toArray(Object[][]::new));
        saveActiveRecords("protocolAssignment", "protocol", cases, DataValidationCase::protocols, start, nextMonth);
        saveActiveRecords("Assignment", "project", cases, DataValidationCase::projects, start, nextMonth);
        saveActiveRecords("Housing", "cage", cases, DataValidationCase::cages, start, nextMonth);
        insertStudyRows("protocolAssignment", new String[]{"Id", "date", "enddate", "protocol", "performedby"},
                new Object[][]{{endedProject.id(), start, null, PROTOCOL_ID, 1004}});
        insertStudyRows("Assignment", new String[]{"Id", "date", "enddate", "project", "performedby"},
                new Object[][]{{endedProject.id(), start, yesterday, PROTOCOL_PROJECT_ID, 1004}});
        insertStudyRows("Housing", new String[]{"Id", "date", "enddate", "cage", "performedby"},
                new Object[][]{{endedProject.id(), start, nextMonth, CAGES[0], 1004}});

        List<DataValidationCase> reported = allCases.stream().filter(DataValidationCase::isReported).toList();
        SelectRowsCommand select = new SelectRowsCommand("study", "dataValidationNotification");
        select.addFilter(idFilter);
        select.setColumns(List.of("Id"));
        List<String> queryIds = select.execute(getApiHelper().getConnection(), getContainerPath()).getRows().stream()
                .map(row -> (String) row.get("Id")).sorted().toList();
        assertEquals("Wrong animals reported by the data validation query", reported.stream().map(DataValidationCase::id).toList(), queryIds);

        log("Verifying the notification grid shows each reported animal's active records");
        enableNotification(DATA_VALIDATION_NOTIFICATION);
        String body = sendDataValidationNotification();
        for (DataValidationCase c : reported)
        {
            List<String> cells = getTexts(Locator.tag("tr").withChild(Locator.tag("td").withChild(Locator.linkWithText(c.id()))).childTag("td").findElements(getDriver()));
            assertEquals("Wrong number of cells for " + c.id(), 5, cells.size());
            assertEquals("Wrong species for " + c.id(), DATA_VALIDATION_SPECIES, cells.get(1));
            assertEquals("Wrong protocols for " + c.id(), expectedCellValues(c.protocols()), Set.of(cells.get(2).split(", ")));
            assertEquals("Wrong projects for " + c.id(), expectedCellValues(c.projects()), Set.of(cells.get(3).split(", ")));
            assertEquals("Wrong housing for " + c.id(), expectedCellValues(c.cages()), Set.of(cells.get(4).split(", ")));
        }
        for (DataValidationCase c : allCases.stream().filter(c -> !c.isReported()).toList())
            Assert.assertFalse("Notification listed " + c.id() + ", which has no issue to report: " + body, body.contains(c.id()));
        String reportHref = Locator.linkWithText("View all").findElement(getDriver()).getAttribute("href");
        Assert.assertNotNull("Report link has no href", reportHref);
        Assert.assertTrue("Report link should open the data validation query: " + reportHref,
                reportHref.endsWith("/query-executeQuery.view?schemaName=study&queryName=dataValidationNotification"));
    }

    private static Set<String> expectedCellValues(List<String> values)
    {
        return values.isEmpty() ? Set.of("None") : Set.copyOf(values);
    }

    /**
     * Saves every value as an active record. Inserting a record closes the animal's open-ended ones, including others in
     * the same request, so all but the last value end in the future and are saved in an earlier request.
     */
    private void saveActiveRecords(String queryName, String valueField, List<DataValidationCase> cases,
                                   Function<DataValidationCase, List<String>> values, String start, String futureEnd)
    {
        List<Object[]> overlapping = new ArrayList<>();
        List<Object[]> openEnded = new ArrayList<>();
        for (DataValidationCase c : cases)
        {
            List<String> animalValues = values.apply(c);
            for (int i = 0; i < animalValues.size(); i++)
            {
                boolean last = i == animalValues.size() - 1;
                (last ? openEnded : overlapping).add(new Object[]{c.id(), start, last ? null : futureEnd, animalValues.get(i), 1004});
            }
        }

        String[] fields = {"Id", "date", "enddate", valueField, "performedby"};
        if (!overlapping.isEmpty())
            insertStudyRows(queryName, fields, overlapping.toArray(Object[][]::new));
        insertStudyRows(queryName, fields, openEnded.toArray(Object[][]::new));
    }

    private void insertStudyRows(String queryName, String[] fields, Object[][] data)
    {
        SimplePostCommand insertCommand = getApiHelper().prepareInsertCommand("study", queryName, "lsid", fields, data);
        getApiHelper().doSaveRows(DATA_ADMIN.getEmail(), insertCommand, getExtraContext());
    }

    /** Sends the notification now, leaves its message open in Dumbster, and returns the recorded body. */
    private String sendDataValidationNotification()
    {
        // re-enabling the recorder clears the messages already captured, so only this send is found
        enableEmailRecorder();
        NotificationAdminPage.beginAt(this, getContainerPath()).clickManuallyTriggerEmail(DATA_VALIDATION_NOTIFICATION);

        goToModule("Dumbster");
        waitForTextWithRefresh(WAIT_FOR_PAGE + WAIT_FOR_JAVASCRIPT, DATA_VALIDATION_SUBJECT);
        EmailRecordTable notifications = new EmailRecordTable(this);
        notifications.clickMessage(notifications.getMessageWithSubjectContaining(DATA_VALIDATION_SUBJECT));
        return notifications.getMessageWithSubjectContaining(DATA_VALIDATION_SUBJECT).getBody();
    }
}
