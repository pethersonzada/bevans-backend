package com.bevans.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;

/** Limite cartográfico offline; coordenadas GeoJSON em longitude, latitude. */
final class TerritorioBrasil {
    private static final double EPS = 1e-10;
    // Tolerância para a generalização cartográfica Natural Earth 1:10m.
    private static final double BUFFER_METROS = 2000;
    private static final double RAIO_TERRA_METROS = 6371000;
    private static final double[][][][] POLIGONOS = carregar();

    private TerritorioBrasil() {}

    private static double[][][][] carregar() {
        try (InputStream in = TerritorioBrasil.class.getResourceAsStream("/geo/brasil-poligonos.json")) {
            if (in == null) throw new IllegalStateException("Limite territorial indisponível.");
            double[][][][] dados = new ObjectMapper().readValue(in, double[][][][].class);
            if (dados.length == 0) throw new IllegalStateException("Limite territorial vazio.");
            return dados;
        } catch (IOException e) {
            throw new IllegalStateException("Limite territorial inválido.", e);
        }
    }

    static boolean contem(double lat, double lon) {
        if (!Double.isFinite(lat) || !Double.isFinite(lon)) return false;
        for (double[][][] poligono : POLIGONOS) {
            int exterior = posicao(poligono[0], lon, lat);
            if (exterior == 2) return true;
            if (exterior == 0) {
                if (pertoDoAnel(poligono[0], lon, lat)) return true;
                continue;
            }
            boolean buraco = false;
            for (int i = 1; i < poligono.length; i++) {
                int interior = posicao(poligono[i], lon, lat);
                if (interior == 2) return true;
                if (interior == 1) {
                    if (pertoDoAnel(poligono[i], lon, lat)) return true;
                    buraco = true; break;
                }
            }
            if (!buraco) return true;
        }
        return false;
    }

    // Distância ponto-segmento em projeção local equiretangular, em metros.
    // Usada apenas para a pequena tolerância cartográfica, não para rotas.
    private static boolean pertoDoAnel(double[][] anel, double lon, double lat) {
        double escalaLat = Math.PI / 180 * RAIO_TERRA_METROS;
        double escalaLon = escalaLat * Math.cos(Math.toRadians(lat));
        double limite2 = BUFFER_METROS * BUFFER_METROS;
        for (int i = 0, j = anel.length - 1; i < anel.length; j = i++) {
            double ax = (anel[j][0] - lon) * escalaLon, ay = (anel[j][1] - lat) * escalaLat;
            double bx = (anel[i][0] - lon) * escalaLon, by = (anel[i][1] - lat) * escalaLat;
            if (Math.min(ax,bx)>BUFFER_METROS || Math.max(ax,bx)<-BUFFER_METROS
                    || Math.min(ay,by)>BUFFER_METROS || Math.max(ay,by)<-BUFFER_METROS) continue;
            double dx = bx - ax, dy = by - ay, comprimento2 = dx*dx + dy*dy;
            double t = comprimento2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax*dx + ay*dy)/comprimento2));
            double x = ax + t*dx, y = ay + t*dy;
            if (x*x + y*y <= limite2) return true;
        }
        return false;
    }

    // 0: exterior; 1: interior; 2: sobre o segmento de fronteira.
    private static int posicao(double[][] anel, double x, double y) {
        boolean dentro = false;
        for (int i = 0, j = anel.length - 1; i < anel.length; j = i++) {
            double ax = anel[j][0], ay = anel[j][1], bx = anel[i][0], by = anel[i][1];
            double dx = bx - ax, dy = by - ay;
            if (x >= Math.min(ax, bx) - EPS && x <= Math.max(ax, bx) + EPS
                    && y >= Math.min(ay, by) - EPS && y <= Math.max(ay, by) + EPS
                    && Math.abs(dx * (y - ay) - dy * (x - ax)) <= EPS) return 2;
            if ((ay > y) != (by > y) && x < ax + dx * (y - ay) / dy) dentro = !dentro;
        }
        return dentro ? 1 : 0;
    }
}
