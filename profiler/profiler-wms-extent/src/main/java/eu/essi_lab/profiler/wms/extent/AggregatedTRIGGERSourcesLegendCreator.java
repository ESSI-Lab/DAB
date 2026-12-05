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


import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import eu.essi_lab.access.datacache.StationRecord;
import eu.essi_lab.profiler.wms.extent.legend.InfoLegend;

public class AggregatedTRIGGERSourcesLegendCreator extends LegendCreator {

    /**
     * The points are coloured by pilot site (see {@link AggregatedTRIGGERSite}): the legend lists the sites, or the site of the
     * given station
     */
    @Override
    public List<InfoLegend> getLegend(String layers, StationRecord station) {
	List<InfoLegend> ret = new ArrayList<>();
	if (station == null) {
	    for (AggregatedTRIGGERSite site : AggregatedTRIGGERSite.values()) {
		ret.add(new InfoLegend(site.getColor(), site.getLabel()));
	    }
	} else if (station.getBbox4326() != null && station.getBbox4326().getSouth() != null && station.getBbox4326().getWest() != null) {
	    double lat = station.getBbox4326().getSouth().doubleValue();
	    double lon = station.getBbox4326().getWest().doubleValue();
	    ret.add(AggregatedTRIGGERSite.nearest(lat, lon)//
		    .map(site -> new InfoLegend(site.getColor(), site.getLabel()))//
		    .orElse(new InfoLegend(AggregatedTRIGGERSite.OTHER_COLOR, "Other")));
	} else {
	    ret.add(getInfoLegend(station.getSourceIdentifier()));
	}
	return ret;
    }

    private InfoLegend getInfoLegend(String sourceId) {
	return new InfoLegend(getColor(sourceId), sourceId);
    }

    @Override
    public Color getColor(String layers) {
	switch (layers) {
	case "aggregated-trigger":
	    return Color.blue;

	default:
	    break;
	}
	return super.getColor(layers);
    }

}
