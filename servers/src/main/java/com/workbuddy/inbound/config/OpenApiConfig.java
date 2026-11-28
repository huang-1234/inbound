package com.workbuddy.inbound.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


/**
 * Swagger UI 的文档元信息。把业务必填头做成全局参数，
 * 这样在页面里点「Try it out」就能直接填，不必逐个接口补 Header。
 */
@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearerAuth";

    @Bean
    public OpenAPI inboundTradeOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("入境游酒店交易链路 · 服务端接口")
                        .version("v1")
                        .description("本地联调用。业务请求必须带 4 个公共头；"
                                + "写操作还需 X-Idempotency-Key。所有金额单位为最小货币单位（分）。"))
                .addSecurityItem(new SecurityRequirement().addList(BEARER))
                .components(new Components().addSecuritySchemes(BEARER,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("u_<数字用户ID>，例如 u_7777")));
    }

    /** OAS 3.0 没有全局参数，用 springdoc 的 customizer 给每个接口补公共头。 */
    @Bean
    public OperationCustomizer commonHeaders() {
        return (Operation operation, org.springframework.web.method.HandlerMethod handler) -> {
            operation.addParametersItem(header("X-Display-Lang", "展示语言：zh-CN / en-US", "en-US", true));
            operation.addParametersItem(header("X-Display-Tz", "IANA 展示时区", "America/New_York", true));
            operation.addParametersItem(header("X-Client-Version", "客户端版本，最低 h5.3.0.0", "h5.3.2.1", true));
            operation.addParametersItem(header("X-Idempotency-Key", "写操作幂等键；写接口必填，每次重试复用同一个值", "", false));
            return operation;
        };
    }

    private static Parameter header(String name, String description, String example, boolean required) {
        return new Parameter()
                .in("header")
                .name(name)
                .description(description)
                .required(required)
                .example(example)
                .schema(new io.swagger.v3.oas.models.media.StringSchema());
    }
}
