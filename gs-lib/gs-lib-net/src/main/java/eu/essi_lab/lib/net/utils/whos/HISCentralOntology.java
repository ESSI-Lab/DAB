package eu.essi_lab.lib.net.utils.whos;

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

/**
 * The HIS-Central ontology. The concept namespace ({@link #HIS_CENTRAL_BASE_URI}) is fixed, since concept URIs are
 * persisted in the harvested metadata; the SPARQL endpoint is provided by the caller, and in the DAB it is read from
 * the configuration (ontology setting with id {@link #HIS_CENTRAL_ONTOLOGY_ID}).
 */
public class HISCentralOntology extends HydroOntology {

    /**
     * Concept namespace. Not to be used as SPARQL endpoint
     */
    public static final String HIS_CENTRAL_HOSTNAME = "http://his-central-ontology.geodab.eu";
    public static final String HIS_CENTRAL_BASE_URI = HIS_CENTRAL_HOSTNAME + "/hydro-ontology";

    /**
     * Id of the ontology setting holding the HIS-Central SPARQL endpoint
     */
    public static final String HIS_CENTRAL_ONTOLOGY_ID = "hisc";

    /**
     * @param sparqlEndpoint the HIS-Central SPARQL endpoint
     */
    public HISCentralOntology(String sparqlEndpoint) {
	super(HIS_CENTRAL_BASE_URI, sparqlEndpoint);
    }
}
