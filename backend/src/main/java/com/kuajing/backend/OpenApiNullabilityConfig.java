package com.kuajing.backend;

import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;
import java.util.Set;

/**
 * 可空对象字段（$ref）规范化为 anyOf[$ref, {type:"null"}]。
 * springdoc 2.8.x 在 OpenAPI 3.1 下对 nullable $ref 产出 {type:"null",$ref} 混合形态，
 * openapi-typescript 忽略该形态导致生成类型丢 null；anyOf 包裹为 codegen 可识别形态。
 * 通用遍历 components.schemas，不硬编码 DTO 名。
 */
@Configuration
public class OpenApiNullabilityConfig {

    @Bean
    public OpenApiCustomizer nullableRefNormalizer() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            for (Schema<?> schema : openApi.getComponents().getSchemas().values()) {
                Map<String, Schema> properties = schema.getProperties();
                if (properties == null) {
                    continue;
                }
                for (Map.Entry<String, Schema> entry : properties.entrySet()) {
                    Schema<?> property = entry.getValue();
                    if (property.get$ref() != null && hasNullSemantics(property)) {
                        ComposedSchema normalized = new ComposedSchema();
                        normalized.addAnyOfItem(new Schema<>().$ref(property.get$ref()));
                        normalized.addAnyOfItem(new Schema<>().types(Set.of("null")));
                        entry.setValue(normalized);
                    }
                }
            }
        };
    }

    private boolean hasNullSemantics(Schema<?> schema) {
        if (Boolean.TRUE.equals(schema.getNullable())) {
            return true;
        }
        return schema.getTypes() != null && schema.getTypes().contains("null");
    }
}