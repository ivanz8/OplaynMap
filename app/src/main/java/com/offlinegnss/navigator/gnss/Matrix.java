package com.offlinegnss.navigator.gnss;

/**
 * Minimal matrix utility for GNSS WLS and EKF calculations.
 */
public class Matrix {
    public final int rows;
    public final int cols;
    public final double[] data;

    public Matrix(int rows, int cols) {
        this.rows = rows;
        this.cols = cols;
        this.data = new double[rows * cols];
    }

    public double get(int r, int c) {
        return data[r * cols + c];
    }

    public void set(int r, int c, double val) {
        data[r * cols + c] = val;
    }

    public static Matrix identity(int size) {
        Matrix m = new Matrix(size, size);
        for (int i = 0; i < size; i++) m.set(i, i, 1.0);
        return m;
    }

    public Matrix transpose() {
        Matrix m = new Matrix(cols, rows);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                m.set(c, r, get(r, c));
            }
        }
        return m;
    }

    public Matrix multiply(Matrix other) {
        if (cols != other.rows) throw new IllegalArgumentException("Matrix dimensions mismatch");
        Matrix m = new Matrix(rows, other.cols);
        for (int r = 0; r < rows; r++) {
            for (int oc = 0; oc < other.cols; oc++) {
                double sum = 0;
                for (int i = 0; i < cols; i++) {
                    sum += get(r, i) * other.get(i, oc);
                }
                m.set(r, oc, sum);
            }
        }
        return m;
    }

    /**
     * Inverts a small square matrix (specifically 4x4 or 8x8 for GNSS).
     * Uses Gauss-Jordan elimination with partial pivoting.
     */
    public Matrix invert() {
        if (rows != cols) throw new IllegalArgumentException("Matrix must be square");
        int n = rows;
        Matrix res = identity(n);
        double[] temp = data.clone();

        for (int i = 0; i < n; i++) {
            int pivot = i;
            for (int j = i + 1; j < n; j++) {
                if (Math.abs(temp[j * n + i]) > Math.abs(temp[pivot * n + i])) pivot = j;
            }

            // Swap rows
            for (int k = 0; k < n; k++) {
                double t = temp[i * n + k];
                temp[i * n + k] = temp[pivot * n + k];
                temp[pivot * n + k] = t;

                t = res.data[i * n + k];
                res.data[i * n + k] = res.data[pivot * n + k];
                res.data[pivot * n + k] = t;
            }

            double d = temp[i * n + i];
            if (Math.abs(d) < 1e-12) return null; // Singular

            for (int k = 0; k < n; k++) {
                temp[i * n + k] /= d;
                res.data[i * n + k] /= d;
            }

            for (int j = 0; j < n; j++) {
                if (i != j) {
                    double f = temp[j * n + i];
                    for (int k = 0; k < n; k++) {
                        temp[j * n + k] -= f * temp[i * n + k];
                        res.data[j * n + k] -= f * res.data[i * n + k];
                    }
                }
            }
        }
        return res;
    }
}
