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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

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

    private static JSONObject gps(String user, String date, double lat, double lon) {

	return new JSONObject().put("userId", user).put("date", date).put("latitude_mean", lat).put("longitude_mean", lon);
    }

    @Test
    public void testStationPositionMostVisitedCell() {

	JSONArray rows = new JSONArray()//
		// 3 days in the Bologna cell [44.50, 44.51) x [11.34, 11.35)
		.put(gps("61", "2025-06-10", 44.501454, 11.341509))//
		.put(gps("61", "2025-06-11", 44.507181, 11.347332))//
		.put(gps("61", "2026-03-17", 44.508015, 11.347445))//
		// 2 more recent days elsewhere (a trip): must not move the station
		.put(gps("61", "2026-03-18", 45.225436, 10.752451))//
		.put(gps("61", "2026-03-19", 45.225440, 10.752460))//
		// a day in the future: ignored
		.put(gps("61", LocalDate.now(ZoneOffset.UTC).plusDays(5).toString(), 45.225440, 10.752460))//
		.put(gps("61", LocalDate.now(ZoneOffset.UTC).plusDays(6).toString(), 45.225440, 10.752460));

	Map<String, TRIGGERTimePosition> positions = AggregatedTRIGGERConnector.getStationPositions(rows, new BigDecimal("0.01"));

	TRIGGERTimePosition position = positions.get("61");
	TestCase.assertEquals(44.505, position.getLatitude(), 1e-9);
	TestCase.assertEquals(11.345, position.getLongitude(), 1e-9);
	// last day spent in the chosen cell
	TestCase.assertEquals(LocalDateTime.parse("2026-03-17T00:00:00"), position.getDateTime());
    }

    @Test
    public void testStationPositionTieAndNegativeCoordinates() {

	JSONArray rows = new JSONArray()//
		// one day in each cell: the most recent one wins
		.put(gps("187", "2025-06-10", 44.501, 11.341))//
		.put(gps("187", "2025-07-01", 40.812729, -73.927956));

	Map<String, TRIGGERTimePosition> positions = AggregatedTRIGGERConnector.getStationPositions(rows, new BigDecimal("0.01"));

	// negative values are floored too: -73.927956 is in [-73.93, -73.92)
	TestCase.assertEquals(40.815, positions.get("187").getLatitude(), 1e-9);
	TestCase.assertEquals(-73.925, positions.get("187").getLongitude(), 1e-9);
    }

    @Test
    public void testStationPositionCellSize() {

	JSONArray rows = new JSONArray().put(gps("61", "2025-06-10", 44.501454, 11.341509));

	Map<String, TRIGGERTimePosition> positions = AggregatedTRIGGERConnector.getStationPositions(rows, new BigDecimal("0.05"));

	// [44.50, 44.55) x [11.30, 11.35)
	TestCase.assertEquals(44.525, positions.get("61").getLatitude(), 1e-9);
	TestCase.assertEquals(11.325, positions.get("61").getLongitude(), 1e-9);
    }

    @Test
    public void testDefaultCellSize() {

	TestCase.assertEquals(0, new BigDecimal("0.01").compareTo(new AggregatedTRIGGERConnectorSetting().getStationCellSize()));
    }

    @Test
    public void testCellSizeAfterReload() {

	AggregatedTRIGGERConnectorSetting setting = new AggregatedTRIGGERConnectorSetting();
	setting.setStationCellSize(0.05);

	// a stored setting is reloaded from its JSON, where the value is parsed as a BigDecimal (it was a
	// ClassCastException during the harvesting)
	AggregatedTRIGGERConnectorSetting reloaded = new AggregatedTRIGGERConnectorSetting(new JSONObject(setting.getObject().toString()));

	List<?> raw = reloaded.getOption(AggregatedTRIGGERConnectorSetting.STATION_CELL_SIZE, Double.class).get().getValues();
	TestCase.assertTrue(raw.getFirst() instanceof BigDecimal);

	TestCase.assertEquals(0, new BigDecimal("0.05").compareTo(reloaded.getStationCellSize()));
	TestCase.assertEquals(0, new BigDecimal("0.01").compareTo(
		new AggregatedTRIGGERConnectorSetting(new JSONObject(new AggregatedTRIGGERConnectorSetting().getObject().toString()))
			.getStationCellSize()));
    }

    @Test
    public void testFutureDay() {

	LocalDate today = LocalDate.now(ZoneOffset.UTC);

	TestCase.assertFalse(AggregatedTRIGGERConnector.isFutureDay(today.toString()));
	TestCase.assertFalse(AggregatedTRIGGERConnector.isFutureDay("2025-06-10"));
	TestCase.assertTrue(AggregatedTRIGGERConnector.isFutureDay(today.plusDays(1).toString()));
    }
}
