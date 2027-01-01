/*
 * Copyright (c) 2025-2026 LabKey Corporation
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

import jakarta.annotation.Nullable;
import org.labkey.api.data.Container;
import org.labkey.api.ldk.notification.EmailLinks;
import org.labkey.api.settings.LookAndFeelProperties;
import org.labkey.api.util.DOM.Renderable;
import org.labkey.api.util.DOM._Attributes;
import org.labkey.api.view.ActionURL;

import java.text.SimpleDateFormat;
import java.util.Date;

import static org.labkey.api.util.DOM.Attribute.style;
import static org.labkey.api.util.DOM.B;
import static org.labkey.api.util.DOM.TD;
import static org.labkey.api.util.DOM.TH;
import static org.labkey.api.util.DOM.at;

public class NotificationHelper
{
    private static final String NOTIFICATION_GRID_TD_STYLE = "padding: 5px; vertical-align: top; border: 1px solid #000000;";

    public static Renderable getNotificationGridCell(Container c, String value, @Nullable String additionalStyle, boolean isHeader, boolean isId)
    {
        Object content = value;
        if (isId && null != value)
        {
            ActionURL idUrl = new ActionURL("ehr", "participantView", c).addParameter("participantId", value);
            content = EmailLinks.link(value, idUrl);
        }

        _Attributes attrs = at(style, NOTIFICATION_GRID_TD_STYLE + (additionalStyle == null ? "" : additionalStyle));
        return isHeader ? TH(attrs, B(content)) : TD(attrs, content);
    }

    public static Renderable getNotificationGridCell(Container c, String value)
    {
        return getNotificationGridCell(c, value, null, false, false);
    }

    public static Renderable getNotificationGridCellHeader(Container c, String value)
    {
        return getNotificationGridCell(c, value, null, true, false);
    }

    public static String getFormattedDate(Container c, Date date)
    {
        SimpleDateFormat dateFormat = new SimpleDateFormat(LookAndFeelProperties.getInstance(c).getDefaultDateFormat());
        return dateFormat.format(date);
    }
}