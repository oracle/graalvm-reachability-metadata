/*
 * Copyright and related rights waived via CC0
 *
 * You should have received a copy of the CC0 legalcode along with this
 * work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */
package tomcat;

import java.io.File;
import java.net.http.HttpResponse;

import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class ServletRequestWrapperTest {
    @TempDir
    File base;

    @Test
    void delegatesRequestAttributesAndRejectsNullReplacement() throws Exception {
        WrappingServlet servlet = new WrappingServlet();
        try (EmbeddedApplication application = new EmbeddedApplication(base)) {
            application.addServlet(servlet);
            application.start();
            HttpResponse<String> response = application.request("GET");
            assertEquals(200, response.statusCode());
        }
        assertEquals("request-1", servlet.delegatedAttribute);
        assertEquals("request-1", servlet.retainedAttribute);
        assertNotNull(servlet.rejection);
        assertFalse(servlet.rejection.getMessage().isBlank());
    }

    /// Wraps the container's request, so the test does not depend on Tomcat's
    /// version-specific `Request` constructors.
    public static class WrappingServlet extends HttpServlet {
        volatile Object delegatedAttribute;
        volatile Object retainedAttribute;
        volatile IllegalArgumentException rejection;

        @Override
        protected void doGet(HttpServletRequest request, HttpServletResponse response) {
            ServletRequestWrapper wrapper = new ServletRequestWrapper(request);
            wrapper.setAttribute("trace", "request-1");
            delegatedAttribute = request.getAttribute("trace");
            try {
                wrapper.setRequest(null);
            } catch (IllegalArgumentException error) {
                rejection = error;
            }
            retainedAttribute = wrapper.getAttribute("trace");
        }
    }
}
