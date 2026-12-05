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
import java.util.Optional;

/**
 * The pilot sites of the TRIGGER wearables campaign. The participants of the aggregated-trigger layer are coloured by site,
 * so that the points of the same area (e.g. Bologna and surroundings) share the same colour on the map and in the legend.
 * A point inside the region of a site (e.g. Switzerland for Geneva) belongs to that site, any other point to the nearest
 * site: a participant near Zurich is closer to Augsburg than to Geneva, but belongs to the Swiss campaign.
 *
 * @author Roberto
 */
public enum AggregatedTRIGGERSite {

    BOLOGNA("Bologna (Italy)", 44.494, 11.343, new Color(214, 39, 40), null), //
    // region: bounding box of Switzerland (south, west, north, east)
    GENEVA("Geneva (Switzerland)", 46.204, 6.143, new Color(31, 119, 180), new double[] { 45.8, 5.9, 47.85, 10.5 }), //
    AUGSBURG("Augsburg (Germany)", 48.371, 10.898, new Color(44, 160, 44), null), //
    HERAKLION("Heraklion (Crete, Greece)", 35.339, 25.144, new Color(255, 127, 14), null);

    /**
     * Points farther than this from every site are drawn with {@link #OTHER_COLOR}. On 30/11/2026 all the points were within
     * 202 km of a site.
     */
    public static final double MAX_DISTANCE_KM = 500;

    public static final Color OTHER_COLOR = Color.GRAY;

    private final String label;
    private final double lat;
    private final double lon;
    private final Color color;
    private final double[] region;

    AggregatedTRIGGERSite(String label, double lat, double lon, Color color, double[] region) {
	this.label = label;
	this.lat = lat;
	this.lon = lon;
	this.color = color;
	this.region = region;
    }

    public String getLabel() {
	return label;
    }

    public Color getColor() {
	return color;
    }

    /**
     * @return the site whose region contains the point or, if none, the nearest site within {@link #MAX_DISTANCE_KM}
     */
    public static Optional<AggregatedTRIGGERSite> nearest(double lat, double lon) {

	for (AggregatedTRIGGERSite site : values()) {
	    if (site.region != null && lat >= site.region[0] && lon >= site.region[1] && lat <= site.region[2]
		    && lon <= site.region[3]) {
		return Optional.of(site);
	    }
	}

	AggregatedTRIGGERSite best = null;
	double bestKm = Double.MAX_VALUE;
	for (AggregatedTRIGGERSite site : values()) {
	    double km = distanceKm(lat, lon, site.lat, site.lon);
	    if (km < bestKm) {
		bestKm = km;
		best = site;
	    }
	}
	return bestKm <= MAX_DISTANCE_KM ? Optional.of(best) : Optional.empty();
    }

    /**
     * @return the colour of the point: the one of the nearest site, or {@link #OTHER_COLOR}
     */
    public static Color getColor(double lat, double lon) {

	return nearest(lat, lon).map(AggregatedTRIGGERSite::getColor).orElse(OTHER_COLOR);
    }

    /**
     * Great-circle (haversine) distance
     */
    static double distanceKm(double lat1, double lon1, double lat2, double lon2) {

	double dLat = Math.toRadians(lat2 - lat1);
	double dLon = Math.toRadians(lon2 - lon1);
	double h = Math.pow(Math.sin(dLat / 2), 2)
		+ Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLon / 2), 2);
	return 6371 * 2 * Math.asin(Math.sqrt(h));
    }
}
