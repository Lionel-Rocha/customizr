package com.vttcaseiro.model;

/** Algo da cena que fica num andar (0 = o andar de base, o unico das cenas sem andares). */
public interface OnFloor {
    int getFloor();

    void setFloor(int floor);
}
