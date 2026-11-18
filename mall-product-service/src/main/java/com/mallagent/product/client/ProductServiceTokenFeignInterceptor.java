package com.mallagent.product.client;

import com.mallagent.framework.security.ServiceTokenSigner;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * mall-product 内部 Feign 调用的服务身份。
 */
@Component
public class ProductServiceTokenFeignInterceptor implements RequestInterceptor {

    private final ServiceTokenSigner signer;

    public ProductServiceTokenFeignInterceptor(ServiceTokenSigner signer) {
        this.signer = signer;
    }

    @Override
    public void apply(RequestTemplate template) {
        String target = template.feignTarget().name();
        template.header(ServiceTokenSigner.HEADER, signer.sign("mall-product", target));
        template.header("X-Caller-Service", "mall-product");
        String traceId = MDC.get("traceId");
        if (traceId != null) {
            template.header("X-Trace-Id", traceId);
        }
    }
}
