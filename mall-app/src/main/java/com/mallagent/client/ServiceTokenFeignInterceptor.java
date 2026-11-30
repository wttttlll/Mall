package com.mallagent.client;

import com.mallagent.framework.security.ServiceTokenSigner;
import com.mallagent.framework.security.ServiceRequestSignature;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * 为内部 Feign 调用添加服务身份与链路标识。
 */
@Component
public class ServiceTokenFeignInterceptor implements RequestInterceptor {

    private final ServiceTokenSigner signer;

    public ServiceTokenFeignInterceptor(ServiceTokenSigner signer) {
        this.signer = signer;
    }

    @Override
    public void apply(RequestTemplate template) {
        String target = template.feignTarget().name();
        template.header(ServiceTokenSigner.HEADER, signer.sign("mall-app", target, template.method(), template.path() + (template.queryLine() == null ? "" : template.queryLine()), ServiceRequestSignature.bodyHash(template.body())));
        template.header("X-Caller-Service", "mall-app");
        String traceId = MDC.get("traceId");
        if (traceId != null) {
            template.header("X-Trace-Id", traceId);
        }
    }
}
