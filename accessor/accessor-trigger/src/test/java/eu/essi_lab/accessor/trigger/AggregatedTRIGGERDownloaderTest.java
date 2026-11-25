package eu.essi_lab.accessor.trigger;

/*-
 * #%L
 * Discovery and Access Broker (DAB)
 * %%
 * Copyright (C) 2021 - 2026 National Research Council of Italy (CNR)/Institute of Technologies and Environmental Intelligence (ITIAm)/ESSI-Lab
 * %%
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 * #L%
 */

import java.net.URI;
import java.util.Date;
import java.util.Optional;

import org.junit.Test;

import eu.essi_lab.lib.utils.ISO8601DateTimeUtils;
import junit.framework.TestCase;

/**
 * Verifies the <code>where</code> clause sent by {@link AggregatedTRIGGERDownloader} to the daily TRIGGER tables.
 */
public class AggregatedTRIGGERDownloaderTest {

    @Test
    public void testWhereClauseWithDayRange() {

	Optional<Date> start = ISO8601DateTimeUtils.parseISO8601ToDate("2025-06-10T00:00:00Z");
	Optional<Date> end = ISO8601DateTimeUtils.parseISO8601ToDate("2026-03-18T00:00:00Z");

	String where = AggregatedTRIGGERDownloader.getWhereClause("61", start, end);

	TestCase.assertEquals("where=userId=61,date%3E%3D2025-06-10,date%3C%3D2026-03-18", where);

	// the operators must be encoded, otherwise the URI can't be built
	URI.create(AggregatedTRIGGERConnector.BASE_URL + "smartwatchlow_daily?select=date,bplow_mean&" + where + "&limit=10000");
    }

    @Test
    public void testWhereClauseDayIsUTC() {

	// late evening in UTC-something must not shift the day
	Optional<Date> start = ISO8601DateTimeUtils.parseISO8601ToDate("2025-06-10T23:30:00Z");

	String where = AggregatedTRIGGERDownloader.getWhereClause("61", start, Optional.empty());

	TestCase.assertEquals("where=userId=61,date%3E%3D2025-06-10", where);
    }

    @Test
    public void testWhereClauseWithoutRange() {

	TestCase.assertEquals("where=userId=61", AggregatedTRIGGERDownloader.getWhereClause("61", Optional.empty(), Optional.empty()));
    }
}
