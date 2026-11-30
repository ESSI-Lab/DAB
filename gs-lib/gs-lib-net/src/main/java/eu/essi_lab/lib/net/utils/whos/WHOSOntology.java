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
 * The WHOS hydro ontology. The concept namespace ({@link #WHOS_BASE_URI}) is fixed, since concept URIs are persisted in
 * the harvested metadata; the SPARQL endpoint is provided by the caller, and in the DAB it is read from the
 * configuration (ontology setting with id {@link #WHOS_ONTOLOGY_ID}).
 */
public class WHOSOntology extends HydroOntology {

    /**
     * Concept namespace. Not to be used as SPARQL endpoint
     */
    public static final String WHOS_BASE_URI = "http://hydro.geodab.eu/hydro-ontology";

    /**
     * Id of the ontology setting holding the WHOS SPARQL endpoint
     */
    public static final String WHOS_ONTOLOGY_ID = "whos";

    /**
     * @param sparqlEndpoint the WHOS SPARQL endpoint
     */
    public WHOSOntology(String sparqlEndpoint) {
	super(WHOS_BASE_URI, sparqlEndpoint);
    }
}
