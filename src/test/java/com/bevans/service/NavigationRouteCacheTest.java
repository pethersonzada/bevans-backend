package com.bevans.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NavigationRouteCacheTest {
    private final NavigationRouteCache cache =
        new NavigationRouteCache(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    private final MapboxGateway.Resultado rota =
        new MapboxGateway.Resultado("VIARIA", "Ok", 0, 1L, 15, null);

    @Test void recusaNovoPedidoQuandoAtingeLimiteEmVoo() throws Exception {
        var iniciados = new CountDownLatch(64);
        var liberar = new CountDownLatch(1);
        var pedidos = new ArrayList<Future<MapboxGateway.Resultado>>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                for (int i = 0; i < 64; i++) {
                    var id = new UUID(0, i);
                    pedidos.add(pool.submit(() -> cache.singleFlight(1L, id, 0, () -> {
                        iniciados.countDown();
                        aguardar(liberar);
                        return rota;
                    })));
                }
                assertTrue(iniciados.await(5, TimeUnit.SECONDS), "As 64 entradas devem estar em voo");
                var excesso = assertTimeout(Duration.ofMillis(500),
                    () -> cache.singleFlight(1L, new UUID(0, 64), 0, () -> rota));
                assertAll(
                    () -> assertEquals("LOCAL", excesso.estado(), "O 65º pedido deve ser recusado"),
                    () -> assertEquals("EmCurso", excesso.codigo()),
                    () -> assertTrue(excesso.retryAfterSegundos() > 0));
            } finally {
                liberar.countDown();
            }
            for (var pedido : pedidos) {
                assertSame(rota, pedido.get(5, TimeUnit.SECONDS));
            }
        }
        assertSame(rota, cache.singleFlight(1L, new UUID(0, 64), 0, () -> rota));
    }

    @Test void cachePorRequestIdRemoveOPrimeiroInseridoAoUltrapassar500() {
        var primeiro = new UUID(0, 0);
        var segundo = new UUID(0, 1);
        var maisNovo = new UUID(0, 500);
        var recalculada = new MapboxGateway.Resultado("VIARIA", "Ok", 0, 2L, 15, null);
        for (int i = 0; i < 500; i++) {
            cache.singleFlight(1L, new UUID(0, i), 0, () -> rota);
        }
        assertSame(rota, cache.singleFlight(1L, primeiro, 0, () -> recalculada));
        cache.singleFlight(1L, maisNovo, 0, () -> rota);
        assertSame(rota, cache.singleFlight(1L, maisNovo, 0, () -> recalculada));
        assertSame(rota, cache.singleFlight(1L, segundo, 0, () -> recalculada));
        assertSame(recalculada, cache.singleFlight(1L, primeiro, 0, () -> recalculada),
            "A 501ª entrada deve expulsar a primeira, mesmo após leitura");
    }

    private static void aguardar(CountDownLatch liberar) {
        try {
            assertTrue(liberar.await(10, TimeUnit.SECONDS), "Os líderes devem ser liberados pelo teste");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            fail("Líder interrompido", ex);
        }
    }
}
