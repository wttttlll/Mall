package com.mallagent.gateway.web;

import io.netty.handler.timeout.ReadTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.support.NotFoundException;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayErrorMapperTest {

    @Test
    void noRouteMapsTo404() {
        GatewayError error = GatewayErrorMapper.resolve(new ResponseStatusException(HttpStatus.NOT_FOUND));
        assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(error.code()).isEqualTo(10003);
    }

    @Test
    void noInstanceMapsTo503() {
        GatewayError error = GatewayErrorMapper.resolve(new NotFoundException("no instance"));
        assertThat(error.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(error.code()).isEqualTo(10503);
    }

    @Test
    void connectFailureMapsTo503() {
        GatewayError error = GatewayErrorMapper.resolve(new ConnectException("refused"));
        assertThat(error.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(error.code()).isEqualTo(10503);
    }

    @Test
    void timeoutMapsTo504() {
        assertThat(GatewayErrorMapper.resolve(ReadTimeoutException.INSTANCE).status())
                .isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        assertThat(GatewayErrorMapper.resolve(new TimeoutException("timeout")).status())
                .isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
    }

    @Test
    void payloadTooLargeMapsTo413() {
        GatewayError error = GatewayErrorMapper.resolve(new DataBufferLimitException("too large"));
        assertThat(error.status()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(error.code()).isEqualTo(10000);
    }

    @Test
    void unknownMapsTo500() {
        GatewayError error = GatewayErrorMapper.resolve(new IllegalStateException("boom"));
        assertThat(error.status()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(error.code()).isEqualTo(10500);
    }
}
