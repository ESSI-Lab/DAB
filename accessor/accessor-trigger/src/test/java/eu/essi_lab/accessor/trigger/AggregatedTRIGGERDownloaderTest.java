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

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

import org.json.JSONObject;
import org.junit.Test;

import eu.essi_lab.accessor.trigger.AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES;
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
    public void testValues() {

	Optional<Date> start = ISO8601DateTimeUtils.parseISO8601ToDate("2025-06-10T00:00:00Z");
	Optional<Date> end = ISO8601DateTimeUtils.parseISO8601ToDate("2026-03-18T00:00:00Z");

	List<JSONObject> rows = Arrays.asList(//
		new JSONObject("{'date':'2025-06-11','bplow_mean':80.4}"), //
		new JSONObject("{'date':'2025-06-10','bplow_mean':79.43}"), //
		new JSONObject("{'date':'2025-06-12','bplow_mean':null}"), // null: skipped
		new JSONObject("{'date':'2025-06-09','bplow_mean':81}"), // before the period: skipped
		new JSONObject("{'date':'2026-03-18','bplow_mean':80.666}"), //
		new JSONObject("{'date':'" + LocalDate.now(ZoneOffset.UTC).plusDays(3) + "','bplow_mean':70}")); // future: skipped

	TreeMap<Date, BigDecimal> values = AggregatedTRIGGERDownloader.getValues(rows, AGGREGATED_TRIGGER_VARIABLES.BPLOWMEAN, start,
		Optional.empty());

	TestCase.assertEquals(3, values.size());
	// sorted by day, at 00:00 UTC, native units (no scaling), 2 decimals
	TestCase.assertEquals(start.get(), values.firstKey());
	TestCase.assertEquals(new BigDecimal("79.43"), values.firstEntry().getValue());
	TestCase.assertEquals(new BigDecimal("80.67"), values.get(end.get()));

	// the end of the period is inclusive
	values = AggregatedTRIGGERDownloader.getValues(rows, AGGREGATED_TRIGGER_VARIABLES.BPLOWMEAN, start, end);
	TestCase.assertEquals(3, values.size());
	TestCase.assertEquals(end.get(), values.lastKey());

	// an earlier end drops the last day
	Optional<Date> earlierEnd = ISO8601DateTimeUtils.parseISO8601ToDate("2026-03-17T00:00:00Z");
	values = AggregatedTRIGGERDownloader.getValues(rows, AGGREGATED_TRIGGER_VARIABLES.BPLOWMEAN, start, earlierEnd);
	TestCase.assertEquals(2, values.size());
    }

    @Test
    public void testWhereClauseWithoutRange() {

	TestCase.assertEquals("where=userId=61", AggregatedTRIGGERDownloader.getWhereClause("61", Optional.empty(), Optional.empty()));
    }
}
