package eu.essi_lab.profiler.wms.extent;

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

import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import eu.essi_lab.profiler.wms.extent.legend.InfoLegend;

/**
 * Points of the aggregated TRIGGER layer coloured by the nearest pilot site (coordinates of real points, 30/11/2026)
 */
public class AggregatedTRIGGERSiteTest {

    @Test
    public void testNearestSite() {

	// Bologna centre and Rimini (the farthest point of the Bologna group, ~109 km)
	Assert.assertEquals(AggregatedTRIGGERSite.BOLOGNA, AggregatedTRIGGERSite.nearest(44.505, 11.345).get());
	Assert.assertEquals(AggregatedTRIGGERSite.BOLOGNA, AggregatedTRIGGERSite.nearest(44.065, 12.575).get());

	Assert.assertEquals(AggregatedTRIGGERSite.GENEVA, AggregatedTRIGGERSite.nearest(46.205, 6.315).get());

	// Chania, in Crete (~110 km from Heraklion)
	Assert.assertEquals(AggregatedTRIGGERSite.HERAKLION, AggregatedTRIGGERSite.nearest(35.515, 23.945).get());

	// near Zurich: closer to Augsburg (~200 km) than to Geneva (~230 km), but in Switzerland, so with Geneva
	Assert.assertEquals(AggregatedTRIGGERSite.GENEVA, AggregatedTRIGGERSite.nearest(47.395, 8.615).get());

	// Augsburg itself and southern Bavaria stay with Augsburg
	Assert.assertEquals(AggregatedTRIGGERSite.AUGSBURG, AggregatedTRIGGERSite.nearest(48.371, 10.898).get());
	Assert.assertEquals(AggregatedTRIGGERSite.AUGSBURG, AggregatedTRIGGERSite.nearest(47.95, 10.6).get());

	// far from every site (New York): drawn in grey
	Assert.assertFalse(AggregatedTRIGGERSite.nearest(40.815, -73.925).isPresent());
	Assert.assertEquals(AggregatedTRIGGERSite.OTHER_COLOR, AggregatedTRIGGERSite.getColor(40.815, -73.925));
    }

    @Test
    public void testDistance() {

	// Bologna - Geneva is about 400 km
	double km = AggregatedTRIGGERSite.distanceKm(44.494, 11.343, 46.204, 6.143);
	Assert.assertTrue("Bologna - Geneva: " + km, km > 400 && km < 450);
    }

    @Test
    public void testLegend() {

	List<InfoLegend> legend = new AggregatedTRIGGERSourcesLegendCreator().getLegend("aggregated-trigger-monitoring-points", null);

	Assert.assertEquals(AggregatedTRIGGERSite.values().length, legend.size());
	Assert.assertEquals(AggregatedTRIGGERSite.BOLOGNA.getLabel(), legend.get(0).getLabel());
	Assert.assertEquals(AggregatedTRIGGERSite.BOLOGNA.getColor(), legend.get(0).getColor());
    }
}
