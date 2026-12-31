/*
 * Copyright (c) 2026 LabKey Corporation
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
package org.labkey.nirc_ehr.notification;

import org.apache.commons.lang3.time.DateUtils;
import org.jetbrains.annotations.Nullable;
import org.junit.Test;
import org.labkey.api.data.Container;
import org.labkey.api.ldk.notification.Notification;
import org.labkey.api.module.Module;
import org.labkey.api.module.ModuleLoader;
import org.labkey.api.query.QueryDefinition;
import org.labkey.api.query.QueryService;
import org.labkey.api.query.QueryUrls;
import org.labkey.api.query.SchemaKey;
import org.labkey.api.security.permissions.AbstractContainerScopingTest;
import org.labkey.api.settings.AppProps;
import org.labkey.api.settings.LookAndFeelProperties;
import org.labkey.api.study.StudyService;
import org.labkey.api.study.TimepointType;
import org.labkey.api.test.TestTimeout;
import org.labkey.api.util.HtmlString;
import org.labkey.api.util.JunitUtil;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.view.ActionURL;
import org.labkey.nirc_ehr.NIRC_EHRModule;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Saved queries named like the module's own return fixed rows, so no NIRC datasets are needed. */
@TestTimeout(120)
public class NIRCNotificationTestCase extends AbstractContainerScopingTest
{
    private static final String ID = "<i>R1</i> & co";
    private static final String ID_2 = "R2";
    private static final String SPECIES = "<i>Rhesus</i> & 1";
    private static final String ROOM = "<i>Room</i> & 1";
    private static final String CAGE = "<i>Cage</i> & 1";
    private static final String TEXT = "<i>Text</i> & more";

    private static final String CELL_STYLE = "padding: 5px; vertical-align: top; border: 1px solid #000000;";

    /** Columns that aren't VARCHAR */
    private static final Map<String, String> TYPES = Map.of("windowStart", "TIMESTAMP", "windowEnd", "TIMESTAMP", "daysOverdue", "INTEGER");

    private final Module _module = ModuleLoader.getInstance().getModule(NIRC_EHRModule.class);
    private final Date _today = new Date();

    private Container _container;

    private void createStudy()
    {
        _container = createContainer("Procedures", ModuleLoader.getInstance().getModule(StudyService.get().getStudyModuleClass()));
        StudyService.get().createStudy(_container, getAdmin(), "Notifications", TimepointType.CONTINUOUS, true, "Animal", "Animals", "Id");
    }

    private static Object[] row(Object... values)
    {
        return values;
    }

    private static String literal(@Nullable Object value, String type)
    {
        String s = value instanceof Date d ? new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(d) : value == null ? null : value.toString();
        return "CAST(" + (s == null ? "NULL" : "'" + s.replace("'", "''") + "'") + " AS " + type + ")";
    }

    /** Create or replace a query that returns {@code rows}, or the columns alone if there are none */
    private void saveQuery(String schema, String name, String columnList, Object[]... rows)
    {
        String[] columns = columnList.split(", ");
        Object[][] selects = rows.length == 0 ? new Object[][]{new Object[columns.length]} : rows;
        String sql = Arrays.stream(selects)
            .map(row -> IntStream.range(0, columns.length)
                .mapToObj(i -> literal(row[i], TYPES.getOrDefault(columns[i], "VARCHAR")) + " AS \"" + columns[i] + "\"")
                .collect(Collectors.joining(", ", "SELECT ", "")))
            .collect(Collectors.joining(" UNION ALL "));
        if (rows.length == 0)
            sql = "SELECT * FROM (" + sql + ") x WHERE 1 = 0";

        QueryDefinition def = QueryService.get().getQueryDef(getAdmin(), _container, schema, name);
        if (def == null)
            def = QueryService.get().createQueryDef(getAdmin(), _container, SchemaKey.fromParts(schema), name);
        def.setSql(sql);
        def.save(getAdmin(), _container);
    }

    /** Removes only differences that don't render, such as the ids links get within a request. It must leave a missing or doubled encoding of &lt; or &amp; visible. */
    private static String normalize(String html)
    {
        return html.replaceAll("<br ?/>", "<br>").replaceAll(" id=\"a_\\d+\"", "").replace("&gt;", ">").replace("&#039;", "'");
    }

    private String date(Date date)
    {
        return new SimpleDateFormat(LookAndFeelProperties.getInstance(_container).getDefaultDateFormat()).format(date);
    }

    private static String link(String text, ActionURL url)
    {
        String href = url.getURIString();
        assertTrue(href, href.startsWith(AppProps.getInstance().getBaseServerUrl() + "/"));
        return "<a href=\"" + PageFlowUtil.filter(href) + "\">" + PageFlowUtil.filter(text) + "</a>";
    }

    private static String htmlCell(String html)
    {
        return "<td style=\"" + CELL_STYLE + "\">" + html + "</td>";
    }

    private static String cell(@Nullable String value)
    {
        return htmlCell(PageFlowUtil.filter(value));
    }

    private String idCell(String id)
    {
        return htmlCell(link(id, new ActionURL("ehr", "participantView", _container).addParameter("participantId", id)));
    }

    private static List<String> cells(String... cells)
    {
        return List.of(cells);
    }

    /** Most of the queries are unsorted, so take the row order from {@code body}. The colors must still alternate. */
    @SafeVarargs
    private static String table(String body, List<String>... rows)
    {
        List<String> sorted = Arrays.stream(rows).map(cells -> normalize(String.join("", cells)))
            .sorted(Comparator.comparingInt(body::indexOf)).toList();
        StringBuilder sb = new StringBuilder("<table style=\"border-collapse: collapse;\"><tr>");
        for (String header : List.of("Id", "Species", "Room", "Cage", "Procedure", "Ordered By", "Window Start", "Window End", "Days Overdue", "Remark"))
            sb.append("<th style=\"").append(CELL_STYLE).append("\"><b>").append(header).append("</b></th>");
        sb.append("</tr>");
        for (int i = 0; i < sorted.size(); i++)
            sb.append("<tr style=\"background-color:").append(i % 2 == 0 ? "#f2f2f2" : "#fff").append("\">").append(sorted.get(i)).append("</tr>");
        return sb.append("</table>").toString();
    }

    private void verifyBody(Notification notification, Function<String, String> expected)
    {
        String name = notification.getClass().getSimpleName();
        HtmlString html = notification.getHtmlBody(_container, getAdmin());
        assertNotNull(name, html);
        String body = normalize(html.toString());
        assertEquals(name, normalize(expected.apply(body)), body);
    }

    private String procedureLink()
    {
        ActionURL url = PageFlowUtil.urlProvider(QueryUrls.class).urlExecuteQuery(_container, "study", "prcOverdue");
        return "<br>" + link("Click here to view Overdue Procedures report with additional actions.", url) + "</html>";
    }

    @Test
    public void testProcedureOverdue()
    {
        createStudy();
        NIRCProcedureOverdueNotification notification = new NIRCProcedureOverdueNotification(_module);
        String columns = "Id, species, room, cage, procedure, orderedBy, windowStart, windowEnd, daysOverdue, remark";
        saveQuery("study", "prcOverdueNotification", columns);
        verifyBody(notification, _ -> "<html><h4>No overdue procedures</h4>" + procedureLink());

        Date start = DateUtils.addDays(_today, -5);
        Date end = DateUtils.addDays(_today, -3);
        saveQuery("study", "prcOverdueNotification", columns,
            row(ID, SPECIES, ROOM, CAGE, TEXT + 1, TEXT + 2, start, end, 3, TEXT + 3),
            row(ID_2, null, null, null, null, null, start, end, 4, null));
        String empty = cell(null);
        verifyBody(notification, body -> "<html><h4>Animals with overdue procedures</h4>" +
            table(body,
                cells(idCell(ID), cell(SPECIES), cell(ROOM), cell(CAGE), cell(TEXT + 1), cell(TEXT + 2), cell(date(start)), cell(date(end)), cell("3"), cell(TEXT + 3)),
                cells(idCell(ID_2), empty, empty, empty, empty, empty, cell(date(start)), cell(date(end)), cell("4"), empty)) +
            procedureLink());
    }

    @Test
    public void testPlaceholdersSendNothing() throws Exception
    {
        for (Notification n : List.of(new NIRCClinicalMoveNotification(), new NIRCDeathNotification(), new NIRCPregnancyOutcomeNotification()))
        {
            assertNull(n.getClass().getSimpleName(), n.createMessage(JunitUtil.getTestContainer(), getAdmin()));
        }
    }
}
