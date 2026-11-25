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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import eu.essi_lab.accessor.trigger.AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES;
import eu.essi_lab.accessor.trigger.AggregatedTRIGGERConnector.UserSeries;

import junit.framework.TestCase;

/**
 * Verifies the <code>select</code> parameter used by {@link AggregatedTRIGGERConnector} to read the daily tables.
 */
public class AggregatedTRIGGERConnectorTest {

    @Test
    public void testSelectParam() {

	TestCase.assertEquals("select=date,userId,bphigh_mean,bplow_mean,bodytemp_mean,skintemp_mean",
		AggregatedTRIGGERConnector.getSelectParam("smartwatchlow_daily?"));

	TestCase.assertEquals("select=date,userId,heartrate_mean,oxygens_mean,breathrate_mean",
		AggregatedTRIGGERConnector.getSelectParam("smartwatchhigh_daily?"));

	String myair = AggregatedTRIGGERConnector.getSelectParam("myair_daily?");
	TestCase.assertTrue(myair.startsWith("select=date,userId,temperature_mean,"));
	TestCase.assertTrue(myair.endsWith(",pc10_mean"));
	// min/max are not harvested
	TestCase.assertFalse(myair.contains("_min") || myair.contains("_max"));
    }

    @Test
    public void testTemporalExtentPerVariable() {

	AggregatedTRIGGERConnector connector = new AggregatedTRIGGERConnector();
	connector.userGpsMap.put("61", new TRIGGERTimePosition(11.35, 44.50, LocalDateTime.parse("2025-06-10T00:00:00")));

	// breathrate is null on the last day and missing on the first one, heartrate is always present;
	// the future day must be ignored by both
	JSONArray rows = new JSONArray()//
		.put(new JSONObject("{'userId':'61','date':'2025-06-10','heartrate_mean':80.1}"))//
		.put(new JSONObject("{'userId':'61','date':'2025-06-11','heartrate_mean':81.2,'breathrate_mean':19.38}"))//
		.put(new JSONObject("{'userId':'61','date':'2026-03-18','heartrate_mean':79.5,'breathrate_mean':null}"))//
		.put(new JSONObject("{'userId':'61','date':'" + LocalDate.now(ZoneOffset.UTC).plusDays(10)
			+ "','heartrate_mean':70,'breathrate_mean':15}"))//
		.put(new JSONObject("{'userId':'999','date':'2025-06-10','heartrate_mean':80}")); // no GPS: skipped

	List<UserSeries> series = connector.aggregateByUser(rows, "smartwatchhigh_daily?");

	TestCase.assertEquals(1, series.size());
	UserSeries user = series.get(0);
	TestCase.assertEquals("61", user.userId);

	TestCase.assertEquals(LocalDateTime.parse("2025-06-10T00:00:00"), user.begin.get(AGGREGATED_TRIGGER_VARIABLES.HEARTRATEMEAN));
	TestCase.assertEquals(LocalDateTime.parse("2026-03-18T00:00:00"), user.end.get(AGGREGATED_TRIGGER_VARIABLES.HEARTRATEMEAN));

	TestCase.assertEquals(LocalDateTime.parse("2025-06-11T00:00:00"), user.begin.get(AGGREGATED_TRIGGER_VARIABLES.BREATHRATEMEAN));
	TestCase.assertEquals(LocalDateTime.parse("2025-06-11T00:00:00"), user.end.get(AGGREGATED_TRIGGER_VARIABLES.BREATHRATEMEAN));

	// oxygens never has a value: no dataset
	TestCase.assertFalse(user.variables.contains(AGGREGATED_TRIGGER_VARIABLES.OXYGENSMEAN));
    }

    @Test
    public void testFutureDay() {

	LocalDate today = LocalDate.now(ZoneOffset.UTC);

	TestCase.assertFalse(AggregatedTRIGGERConnector.isFutureDay(today.toString()));
	TestCase.assertFalse(AggregatedTRIGGERConnector.isFutureDay("2025-06-10"));
	TestCase.assertTrue(AggregatedTRIGGERConnector.isFutureDay(today.plusDays(1).toString()));
    }
}
