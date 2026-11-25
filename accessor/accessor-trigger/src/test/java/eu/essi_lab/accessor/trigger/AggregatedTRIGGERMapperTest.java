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

import java.io.InputStream;
import java.time.LocalDateTime;

import org.json.JSONObject;
import org.junit.Test;

import eu.essi_lab.iso.datamodel.classes.GeographicBoundingBox;
import eu.essi_lab.iso.datamodel.classes.MIPlatform;
import eu.essi_lab.iso.datamodel.classes.TemporalExtent;
import eu.essi_lab.lib.utils.IOStreamUtils;
import eu.essi_lab.model.GSSource;
import eu.essi_lab.model.resource.CoreMetadata;
import eu.essi_lab.model.resource.Dataset;
import eu.essi_lab.model.resource.InterpolationType;
import eu.essi_lab.model.resource.OriginalMetadata;
import junit.framework.TestCase;

/**
 * Verifies that {@link AggregatedTRIGGERMapper} maps real <code>*_daily</code> API payloads using the actual
 * JSON field names, one timeseries per user × mean variable, and a single representative GPS point.
 */
public class AggregatedTRIGGERMapperTest {

    private AggregatedTRIGGERMapper mapper = new AggregatedTRIGGERMapper();

    private JSONObject readFixture(String name) throws Exception {

	InputStream stream = AggregatedTRIGGERMapperTest.class.getClassLoader().getResourceAsStream(name);
	TestCase.assertNotNull(stream);

	JSONObject object = new JSONObject(IOStreamUtils.asUTF8String(stream));
	stream.close();
	return object;
    }

    private TRIGGERTimePosition position(String date, double lon, double lat) {

	return new TRIGGERTimePosition(lon, lat, LocalDateTime.parse(date + "T00:00:00"));
    }

    @Test
    public void testMyairVariable() throws Exception {

	JSONObject object = readFixture("aggregatedTriggerMyairDaily.json");

	LocalDateTime begin = LocalDateTime.of(2025, 10, 1, 0, 0);
	LocalDateTime end = LocalDateTime.of(2025, 10, 17, 0, 0);

	OriginalMetadata originalMD = AggregatedTRIGGERMapper.create(//
		object, //
		AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES.PM1MEAN.name(), //
		"myair_daily?", //
		position("2025-10-17", 11.35, 44.49), //
		begin, //
		end);

	Dataset dataset = (Dataset) mapper.execMapping(originalMD, new GSSource());

	CoreMetadata core = dataset.getHarmonizedMetadata().getCoreMetadata();

	TestCase.assertNotNull(core.getTitle());
	TestCase.assertTrue(core.getTitle().contains("124"));
	TestCase.assertFalse(core.getTitle().contains("2025-10-17"));

	GeographicBoundingBox bbox = core.getBoundingBox();
	TestCase.assertNotNull(bbox);
	TestCase.assertEquals(44.49, bbox.getNorth());
	TestCase.assertEquals(44.49, bbox.getSouth());
	TestCase.assertEquals(11.35, bbox.getWest());
	TestCase.assertEquals(11.35, bbox.getEast());

	// station model: a time series at a fixed point, no trajectory (no bounding polygon)
	TestCase.assertFalse(core.getMIMetadata().getDataIdentification().getBoundingPolygons().hasNext());
	TestCase.assertEquals(InterpolationType.AVERAGE, dataset.getExtensionHandler().getTimeInterpolation().get());

	TemporalExtent extent = core.getMIMetadata().getDataIdentification().getTemporalExtent();
	TestCase.assertNotNull(extent);
	TestCase.assertTrue(extent.getBeginPosition().startsWith("2025-10-01"));
	TestCase.assertTrue(extent.getEndPosition().startsWith("2025-10-17"));

	MIPlatform platform = core.getMIMetadata().getMIPlatform();
	TestCase.assertEquals("trigger-unibo:124", platform.getMDIdentifierCode());

	String linkage = core.getMIMetadata().getDistribution().getDistributionOnline().getLinkage();
	TestCase.assertEquals(AggregatedTRIGGERConnector.BASE_URL + "myair_daily?where=userId=124", linkage);
    }

    @Test
    public void testSmartwatchlowVariable() throws Exception {

	JSONObject object = readFixture("aggregatedTriggerSmartwatchlowDaily.json");

	OriginalMetadata originalMD = AggregatedTRIGGERMapper.create(//
		object, //
		AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES.BPHIGHMEAN.name(), //
		"smartwatchlow_daily?", //
		position("2026-01-09", 11.35, 44.49), //
		LocalDateTime.of(2026, 1, 1, 0, 0), //
		LocalDateTime.of(2026, 1, 9, 0, 0));

	Dataset dataset = (Dataset) mapper.execMapping(originalMD, new GSSource());

	CoreMetadata core = dataset.getHarmonizedMetadata().getCoreMetadata();

	TestCase.assertNotNull(core.getTitle());
	TestCase.assertTrue(core.getTitle().contains("173"));

	String linkage = core.getMIMetadata().getDistribution().getDistributionOnline().getLinkage();
	TestCase.assertEquals(AggregatedTRIGGERConnector.BASE_URL + "smartwatchlow_daily?where=userId=173", linkage);
    }

    @Test
    public void testSmartwatchhighVariable() throws Exception {

	JSONObject object = readFixture("aggregatedTriggerSmartwatchhighDaily.json");

	OriginalMetadata originalMD = AggregatedTRIGGERMapper.create(//
		object, //
		AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES.HEARTRATEMEAN.name(), //
		"smartwatchhigh_daily?", //
		position("2026-01-09", 11.35, 44.49), //
		LocalDateTime.of(2026, 1, 9, 0, 0), //
		LocalDateTime.of(2026, 1, 9, 0, 0));

	Dataset dataset = (Dataset) mapper.execMapping(originalMD, new GSSource());

	CoreMetadata core = dataset.getHarmonizedMetadata().getCoreMetadata();

	TestCase.assertNotNull(core.getTitle());
	TestCase.assertTrue(core.getTitle().contains("Heart Rate"));
    }

    /**
     * <code>oxygens_mean</code> is <code>null</code> in the fixture: mapping must be skipped.
     */
    @Test
    public void testNullVariableIsSkipped() throws Exception {

	JSONObject object = readFixture("aggregatedTriggerSmartwatchhighDaily.json");

	OriginalMetadata originalMD = AggregatedTRIGGERMapper.create(//
		object, //
		AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES.OXYGENSMEAN.name(), //
		"smartwatchhigh_daily?", //
		position("2026-01-09", 11.35, 44.49), //
		LocalDateTime.of(2026, 1, 9, 0, 0), //
		LocalDateTime.of(2026, 1, 9, 0, 0));

	Dataset dataset = (Dataset) mapper.execMapping(originalMD, new GSSource());

	CoreMetadata core = dataset.getHarmonizedMetadata().getCoreMetadata();

	TestCase.assertNull(core.getTitle());
    }

    @Test
    public void testIsMeanFilter() {

	TestCase.assertTrue(AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES.PM1MEAN.isMean());
	TestCase.assertFalse(AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES.PM1MIN.isMean());
	TestCase.assertFalse(AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES.PM1MAX.isMean());
    }
}
