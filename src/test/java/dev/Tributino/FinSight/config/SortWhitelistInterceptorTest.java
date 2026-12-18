package dev.Tributino.FinSight.config;

import dev.Tributino.FinSight.exception.InvalidSortException;
import dev.Tributino.FinSight.validation.AllowedSort;
import dev.Tributino.FinSight.validation.SortScope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SortWhitelistInterceptorTest {

    static class Stub {
        @SuppressWarnings("unused")
        public void list(@AllowedSort(SortScope.TRANSACTION) Pageable pageable) {
        }

        @SuppressWarnings("unused")
        public void unrestricted(Pageable pageable) {
        }
    }

    private final SortWhitelistInterceptor interceptor = new SortWhitelistInterceptor();

    private boolean run(String method, String... sorts) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        for (String sort : sorts) {
            request.addParameter("sort", sort);
        }
        HandlerMethod handler = new HandlerMethod(new Stub(), Stub.class.getMethod(method, Pageable.class));
        return interceptor.preHandle(request, new MockHttpServletResponse(), handler);
    }

    @Test
    @DisplayName("no sort, allowed fields, directions and several params pass")
    void allowedPasses() {
        assertDoesNotThrow(() -> assertTrue(run("list")));
        assertDoesNotThrow(() -> run("list", "amount,desc"));
        assertDoesNotThrow(() -> run("list", "amount", "id,ASC"));
        assertDoesNotThrow(() -> run("list", "amount,transactionDate,desc"));
    }

    @Test
    @DisplayName("any field outside the whitelist is rejected, even mixed with allowed ones")
    void forbiddenFails() {
        assertThrows(InvalidSortException.class, () -> run("list", "account.user.password"));
        assertThrows(InvalidSortException.class, () -> run("list", "amount,sideways"));
        assertThrows(InvalidSortException.class, () -> run("list", "amount", "bogus,desc"));
        assertThrows(InvalidSortException.class, () -> run("list", "amount,bogus,desc"));
    }

    @Test
    @DisplayName("endpoints without @AllowedSort are not touched")
    void unannotatedIsIgnored() {
        assertDoesNotThrow(() -> run("unrestricted", "whatever"));
    }
}