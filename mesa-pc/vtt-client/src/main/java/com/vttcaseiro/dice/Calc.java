package com.vttcaseiro.dice;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Calculadora do chat (/calc): numeros e dados (2d6, d20) com + - * / e parenteses. Divisao arredonda pra baixo, como
 * no D&D. O detalhe mostra o que cada dado tirou: "(2d6[3,5]+3)*2".
 */
public final class Calc {
    public record Result(long total, String detail) {
    }

    static final int MAX_LENGTH = 200;
    static final int MAX_DICE = 100;
    static final int MAX_SIDES = 1000;

    private final String src;
    private final Random random;
    private int pos;
    private final StringBuilder detail = new StringBuilder();

    private Calc(String src, Random random) {
        this.src = src;
        this.random = random;
    }

    public static Result eval(String expression) throws DiceException {
        return eval(expression, new java.security.SecureRandom());
    }

    public static Result eval(String expression, Random random) throws DiceException {
        if (expression == null || expression.isBlank()) throw new DiceException("Escreva a conta: /calc (2d6+3)*2");
        String s = expression.replaceAll("\\s+", "").toLowerCase(java.util.Locale.ROOT).replace('x', '*').replace('×', '*')
                .replace('÷', '/');
        if (s.length() > MAX_LENGTH) throw new DiceException("Conta comprida demais.");
        Calc c = new Calc(s, random);
        long v;
        try {
            v = c.sum();
        } catch (ArithmeticException ex) {
            throw new DiceException("Número grande demais.");
        }
        if (c.pos != s.length()) throw new DiceException("Não entendi a conta perto de \"" + s.substring(c.pos) + "\".");
        return new Result(v, c.detail.toString());
    }

    private long sum() throws DiceException {
        long v = product();
        while (pos < src.length() && (peek() == '+' || peek() == '-')) {
            char op = src.charAt(pos++);
            detail.append(op);
            long r = product();
            v = op == '+' ? Math.addExact(v, r) : Math.subtractExact(v, r);
        }
        return v;
    }

    private long product() throws DiceException {
        long v = unary();
        while (pos < src.length() && (peek() == '*' || peek() == '/')) {
            char op = src.charAt(pos++);
            detail.append(op);
            long r = unary();
            if (op == '*') v = Math.multiplyExact(v, r);
            else {
                if (r == 0) throw new DiceException("Divisão por zero.");
                v = Math.floorDiv(v, r);
            }
        }
        return v;
    }

    private long unary() throws DiceException {
        if (pos < src.length() && peek() == '-') {
            pos++;
            detail.append('-');
            return -unary();
        }
        if (pos < src.length() && peek() == '(') {
            pos++;
            detail.append('(');
            long v = sum();
            if (pos >= src.length() || peek() != ')') throw new DiceException("Faltou fechar o parêntese.");
            pos++;
            detail.append(')');
            return v;
        }
        return atom();
    }

    /** Numero, ou dado: [N]dM. */
    private long atom() throws DiceException {
        int start = pos;
        long n = number();
        boolean hasCount = pos > start;
        if (pos < src.length() && peek() == 'd') {
            pos++;
            int sidesStart = pos;
            long sides = number();
            if (pos == sidesStart) throw new DiceException("Dado sem lados: escreva tipo 2d6.");
            long count = hasCount ? n : 1;
            if (count < 1 || count > MAX_DICE) throw new DiceException("De 1 a " + MAX_DICE + " dados por vez.");
            if (sides < 2 || sides > MAX_SIDES) throw new DiceException("Dado de 2 a " + MAX_SIDES + " lados.");
            List<String> faces = new ArrayList<>();
            long total = 0;
            for (int i = 0; i < count; i++) {
                int f = 1 + random.nextInt((int) sides);
                faces.add(String.valueOf(f));
                total += f;
            }
            detail.append(count).append('d').append(sides).append('[').append(String.join(",", faces)).append(']');
            return total;
        }
        if (!hasCount) throw new DiceException(pos < src.length()
                ? "Não entendi a conta perto de \"" + src.substring(pos) + "\"." : "A conta terminou no meio.");
        detail.append(n);
        return n;
    }

    private long number() throws DiceException {
        long v = 0;
        int start = pos;
        while (pos < src.length() && Character.isDigit(peek())) {
            if (pos - start > 9) throw new DiceException("Número grande demais.");
            v = v * 10 + (src.charAt(pos++) - '0');
        }
        return v;
    }

    private char peek() {
        return src.charAt(pos);
    }
}
