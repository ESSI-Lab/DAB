package eu.essi_lab.profiler.om;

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

import java.util.Optional;

import org.junit.Assert;
import org.junit.Test;

/**
 * Tests the public base URL used to build the download links
 */
public class OMRequestUtilsPublicURLTest {

    @Test
    public void awsWhenNoEndpointTest() {

	Assert.assertEquals("https://his-central.s3.us-east-1.amazonaws.com", OMRequestUtils.buildPublicURL(Optional.empty(), "his-central"));
	Assert.assertEquals("https://his-central.s3.us-east-1.amazonaws.com", OMRequestUtils.buildPublicURL(Optional.of("  "), "his-central"));
    }

    @Test
    public void endpointPathStyleTest() {

	Assert.assertEquals("https://minio.example.org:9000/his-central",
		OMRequestUtils.buildPublicURL(Optional.of("https://minio.example.org:9000"), "his-central"));

	Assert.assertEquals("https://minio.example.org:9000/his-central",
		OMRequestUtils.buildPublicURL(Optional.of(" https://minio.example.org:9000/ "), "his-central"));
    }
}
