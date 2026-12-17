package dev.Tributino.FinSight.config;

import dev.Tributino.FinSight.exception.InvalidSortException;
import dev.Tributino.FinSight.validation.AllowedSort;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.MethodParameter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

public class SortWhitelistInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        String[] sortValues = request.getParameterValues("sort");
        if (sortValues == null) {
            return true;
        }

        for (MethodParameter parameter : handlerMethod.getMethodParameters()) {
            AllowedSort allowed = parameter.getParameterAnnotation(AllowedSort.class);
            if (allowed != null) {
                validate(sortValues, allowed);
            }
        }
        return true;
    }

    private void validate(String[] sortValues, AllowedSort allowed) {
        for (String value : sortValues) {
            for (String token : value.split(",")) {
                String property = token.trim();
                if (property.isEmpty()
                        || property.equalsIgnoreCase("asc")
                        || property.equalsIgnoreCase("desc")) {
                    continue;
                }
                if (!allowed.value().allows(property)) {
                    throw new InvalidSortException();
                }
            }
        }
    }
}