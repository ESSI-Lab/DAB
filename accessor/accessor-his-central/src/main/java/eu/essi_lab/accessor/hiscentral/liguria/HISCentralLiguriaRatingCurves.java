package eu.essi_lab.accessor.hiscentral.liguria;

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

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.model.ratings.Formula;
import eu.essi_lab.model.ratings.FormulaRange;
import eu.essi_lab.model.ratings.RatingCurve;
import eu.essi_lab.model.ratings.RatingCurves;

/**
 * Builds the {@link RatingCurves} of a station from the rows published by the ARPAL {@code HIS_Curve} (definitive
 * curves, published in the hydrological yearbooks) and {@code HIS_Curve_Speditiv} (expeditious curves) endpoints.
 * <p>
 * Each row is a curve with its validity period ({@code DTRF_BEG}, {@code DTRF_END}, the latter is null for curves
 * still in use) and up to {@value #MAX_BRANCHES} branches: branch {@code n} is valid for water levels from
 * {@code CRLVn} (m) to {@code CRLV(n+1)} and its discharge (m3/s) is given by the formula {@code DISCn_OK} in the
 * variable {@code CRLV}, e.g.:
 *
 * <pre>
 * {"CODE": "AIROL", "DTRF_BEG": "2023-11-02T19:00:00", "DTRF_END": "2024-10-10T03:30:00",
 *  "CRLV1": 1.5, "DISC1_OK": "(-0.1483*(CRLV)^3 +28.576*(CRLV)^2 -76.723*(CRLV) +53.289)",
 *  "CRLV2": 4.89, "DISC2_OK": "(-2.023*(CRLV)^3 +64.474*(CRLV)^2 -314.58*(CRLV) +577.4)",
 *  "CRLV3": 8.49, "DISC3_OK": "(100.35*(CRLV) +463.99)",
 *  "CRLV4": null, "DISC4_OK": null}
 * </pre>
 *
 * A branch with formula {@value #NO_DISCHARGE} has no discharge; a level without formula only closes the previous
 * branch. The maximum level of the last branch is not published yet, so the points of an open last branch are sampled
 * up to {@value #OPEN_BRANCH_EXTENSION} m above its lower limit.
 */
public class HISCentralLiguriaRatingCurves {

    /**
     * Definitive rating curves, published in the hydrological yearbooks
     */
    public static final String DEFINITIVE = "HIS_Curve";

    /**
     * Expeditious rating curves
     */
    public static final String EXPEDITIOUS = "HIS_Curve_Speditiv";

    static final int MAX_BRANCHES = 4;

    static final String NO_DISCHARGE = "-9999";

    static final double OPEN_BRANCH_EXTENSION = 1.0;

    private static final int RATING_CURVE_POINTS = 50;

    private static final String LEVEL_VARIABLE = "CRLV";

    private HISCentralLiguriaRatingCurves() {
    }

    /**
     * @param curveType {@link #DEFINITIVE} or {@link #EXPEDITIOUS}
     * @return {@code true} if the given value is one of the supported rating curve endpoints
     */
    public static boolean isCurveType(String curveType) {

	return DEFINITIVE.equals(curveType) || EXPEDITIOUS.equals(curveType);
    }

    /**
     * @param rows the rows of a single station
     * @param stationCode the station code
     * @param stationName the station name
     */
    public static RatingCurves toRatingCurves(JSONArray rows, String stationCode, String stationName) {

	List<RatingCurve> curves = new ArrayList<>();

	for (int i = 0; i < rows.length(); i++) {

	    JSONObject row = rows.getJSONObject(i);
	    Formula formula = toFormula(row);
	    if (formula.isEmpty()) {
		GSLoggerFactory.getLogger(HISCentralLiguriaRatingCurves.class).warn("No valid branch in rating curve of station {} from {}",
			stationCode, row.optString("DTRF_BEG"));
		continue;
	    }

	    List<FormulaRange> ranges = formula.getRanges();
	    double min = ranges.get(0).getLowerBound();
	    FormulaRange last = ranges.get(ranges.size() - 1);
	    double max = Double.isFinite(last.getUpperBound()) ? last.getUpperBound() : last.getLowerBound() + OPEN_BRANCH_EXTENSION;

	    RatingCurve curve = RatingCurve.ofInstants(parseTime(row.optString("DTRF_BEG", null)), parseTime(row.optString("DTRF_END", null)));
	    curve.setFormula(formula);
	    curve.setMinLevel(min);
	    curve.setMaxLevel(max);
	    curve.setNumberOfPoints(RATING_CURVE_POINTS);
	    curve.generatePoints();
	    curves.add(curve);
	}

	curves.sort(Comparator.comparing(c -> c.getBeginTime().orElse(null), Comparator.nullsFirst(Comparator.naturalOrder())));

	RatingCurves ret = new RatingCurves(stationCode, stationName);
	ret.getCurves().addAll(curves);
	return ret;
    }

    /**
     * @return the branches of the given curve row, as a piece-wise formula in the variable {@code h}
     */
    static Formula toFormula(JSONObject row) {

	Formula formula = new Formula();

	List<Double> levels = new ArrayList<>();
	List<String> expressions = new ArrayList<>();
	for (int n = 1; n <= MAX_BRANCHES; n++) {
	    Object level = row.opt(LEVEL_VARIABLE + n);
	    if (level == null || level == JSONObject.NULL) {
		break;
	    }
	    levels.add(Double.valueOf(level.toString()));
	    expressions.add(row.isNull("DISC" + n + "_OK") ? null : row.getString("DISC" + n + "_OK").trim());
	}

	for (int k = 0; k < levels.size(); k++) {

	    String expression = expressions.get(k);
	    if (expression == null || expression.isEmpty() || expression.equals(NO_DISCHARGE)) {
		continue;
	    }

	    double lower = levels.get(k);
	    double upper = k + 1 < levels.size() ? levels.get(k + 1) : Double.POSITIVE_INFINITY;
	    String range = Double.isFinite(upper) ? lower + "<=h<" + upper : "h>=" + lower;

	    formula.addRange(new FormulaRange(lower, upper, range, expression.replace(LEVEL_VARIABLE, "h")));
	}

	return formula;
    }

    /**
     * @param time e.g. 2023-11-02T19:00:00 (UTC)
     */
    static Instant parseTime(String time) {

	if (time == null || time.isBlank()) {
	    return null;
	}
	return LocalDateTime.parse(time.trim()).toInstant(ZoneOffset.UTC);
    }
}
