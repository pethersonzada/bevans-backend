package com.bevans.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;

/** Limite cartográfico offline; coordenadas GeoJSON em longitude, latitude. */
final class TerritorioBrasil {
    private static final double EPS = 1e-10;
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
            if (exterior == 0) continue;
            boolean buraco = false;
            for (int i = 1; i < poligono.length; i++) {
                int interior = posicao(poligono[i], lon, lat);
                if (interior == 2) return true;
                if (interior == 1) { buraco = true; break; }
            }
            if (!buraco) return true;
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
