package com.vigil.api.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;

public record ApiProblem(String type, String title, int status, String detail, String code,
                         @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, String> fieldErrors) {}
