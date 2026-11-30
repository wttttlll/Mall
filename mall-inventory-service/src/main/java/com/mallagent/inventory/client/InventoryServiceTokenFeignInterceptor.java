package com.mallagent.inventory.client;

import com.mallagent.framework.security.ServiceTokenSigner;
import com.mallagent.framework.security.ServiceRequestSignature;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * mall-inventory 内部 Feign 调用的服务身份。
 */
@Component
public class InventoryServiceTokenFeignInterceptor implements RequestInterceptor {

    private final ServiceTokenSigner signer;

    public InventoryServiceTokenFeignInterceptor(ServiceTokenSigner signer) {
        this.signer = signer;
    }

    @Override
    public void apply(RequestTemplate template) {
        String target = template.feignTarget().name();
        template.header(ServiceTokenSigner.HEADER, signer.sign("mall-inventory", target, template.method(), template.path() + (template.queryLine() == null ? "" : template.queryLine()), ServiceRequestSignature.bodyHash(template.body())));
        template.header("X-Caller-Service", "mall-inventory");
        String traceId = MDC.get("traceId");
        if (traceId != null) {
            template.header("X-Trace-Id", traceId);
        }
    }
}
