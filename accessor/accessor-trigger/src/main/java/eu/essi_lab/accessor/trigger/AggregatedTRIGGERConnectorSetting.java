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
import java.util.List;

import eu.essi_lab.cfga.gs.setting.connector.HarvestedConnectorSetting;
import eu.essi_lab.cfga.option.DoubleOptionBuilder;
import eu.essi_lab.cfga.option.Option;
import org.json.JSONObject;

/**
 * @author Roberto
 */
public class AggregatedTRIGGERConnectorSetting extends HarvestedConnectorSetting {

    /**
     *
     */
    private static final int DEFAULT_PAGE_SIZE = 100;

    public static final String STATION_CELL_SIZE = "STATION_CELL_SIZE";

    /**
     * 0.01° is ~1.1 km north-south and ~0.8 km east-west at 45° N
     */
    public static final double DEFAULT_STATION_CELL_SIZE = 0.01;

    public AggregatedTRIGGERConnectorSetting() {

	Option<Double> cellSizeOption = DoubleOptionBuilder.get().//
		withKey(STATION_CELL_SIZE).//
		withLabel("Size in degrees of the grid cells used to locate the stations: each station is placed at the center of the"
			+ " cell where the participant was found on most days (0.01° is about 1 km)").//
		withValue(DEFAULT_STATION_CELL_SIZE).//
		withMinValue(0.0001).//
		required().//
		cannotBeDisabled().//
		build();

	addOption(cellSizeOption);
    }

    /**
     * @return the station grid cell size, in degrees
     */
    public BigDecimal getStationCellSize() {

	// once the setting is stored and reloaded the value is the number parsed from the JSON (a BigDecimal, not a Double),
	// so it is read as a generic Number to avoid a ClassCastException
	List<?> values = getOption(STATION_CELL_SIZE, Double.class).//
		map(Option::getValues).//
		orElse(List.of());

	Object value = values.isEmpty() ? null : values.getFirst();
	if (value instanceof Number number) {
	    return new BigDecimal(number.toString());
	}

	return BigDecimal.valueOf(DEFAULT_STATION_CELL_SIZE);
    }

    /**
     * @param size the station grid cell size, in degrees
     */
    public void setStationCellSize(double size) {

	getOption(STATION_CELL_SIZE, Double.class).get().setValue(size);
    }

    /**
     * @param object
     */
    public AggregatedTRIGGERConnectorSetting(JSONObject object) {

	super(object);
    }

    /**
     * @param object
     */
    public AggregatedTRIGGERConnectorSetting(String object) {

	super(object);
    }

    @Override
    protected String initConnectorType() {

	return AggregatedTRIGGERConnector.TYPE;
    }

    @Override
    protected String initSettingName() {

	return "Aggregated TRIGGER Connector settings";
    }

    /**
     * @return
     */
    protected int getDefaultPageSize() {

	return DEFAULT_PAGE_SIZE;
    }
}
