/*
 * Copyright and related rights waived via CC0
 *
 * You should have received a copy of the CC0 legalcode along with this
 * work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */
package tomcat;

import java.io.File;
import java.net.http.HttpResponse;

import jakarta.servlet.ServletResponseWrapper;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ServletResponseWrapperTest {
    @TempDir
    File base;

    @Test
    void delegatesContentTypeAndRejectsNullReplacement() throws Exception {
        WrappingServlet servlet = new WrappingServlet();
        try (EmbeddedApplication application = new EmbeddedApplication(base)) {
            application.addServlet(servlet);
            application.start();
            HttpResponse<String> response = application.request("GET");
            assertEquals(200, response.statusCode());
            assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("text/plain"));
        }
        assertTrue(servlet.delegatedContentType.startsWith("text/plain"));
        assertNotNull(servlet.rejection);
        assertFalse(servlet.rejection.getMessage().isBlank());
    }

    /// Wraps the container's response, so the test does not depend on Tomcat's
    /// version-specific `Connector.createResponse` signatures.
    public static class WrappingServlet extends HttpServlet {
        volatile String delegatedContentType;
        volatile IllegalArgumentException rejection;

        @Override
        protected void doGet(HttpServletRequest request, HttpServletResponse response) {
            ServletResponseWrapper wrapper = new ServletResponseWrapper(response);
            wrapper.setContentType("text/plain");
            delegatedContentType = response.getContentType();
            try {
                wrapper.setResponse(null);
            } catch (IllegalArgumentException error) {
                rejection = error;
            }
        }
    }
}
