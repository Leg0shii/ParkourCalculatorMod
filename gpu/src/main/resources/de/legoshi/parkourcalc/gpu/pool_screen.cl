#ifndef MAX_W
#define MAX_W 24
#endif
#ifndef MAX_G
#define MAX_G 12
#endif
#ifndef REFINE_BEST
#define REFINE_BEST 2
#endif
#ifndef REF
#define REF 36
#endif
#ifndef UNIT_STEPS
#define UNIT_STEPS 12
#endif
#ifndef UNIT_REFINE
#define UNIT_REFINE 4
#endif
#ifndef UNIT_LEVELS
#define UNIT_LEVELS 2
#endif
#ifndef UNIT_LEVELS_FINE
#define UNIT_LEVELS_FINE 4
#endif
#ifndef SWEEP_PASSES
#define SWEEP_PASSES 3
#endif
#ifndef THETA_LEVELS
#define THETA_LEVELS 4
#endif
#ifndef POLISH_MAX_DEFICIT
#define POLISH_MAX_DEFICIT 0.08f
#endif
#ifndef POLISH_MAX_TRIALS
#define POLISH_MAX_TRIALS 20
#endif
#ifndef THETA_FINE
#define THETA_FINE 2.0e-5f
#endif
#ifndef RESTART_EVERY
#define RESTART_EVERY 6
#endif
#ifndef WINDOW_CELLS
#define WINDOW_CELLS 2
#endif
#ifndef WINDOW_CELLS_MULTI
#define WINDOW_CELLS_MULTI 4
#endif
#ifndef COARSE_CUT
#define COARSE_CUT 0.35f
#endif
#define SLOTS 36
#define PI_F 3.14159265358979f
#define TWO_PI_F 6.28318530717959f
#define MAX_THETAS 9
#define SH_N 0
#define SH_W 1
#define SH_G 2
#define SH_MAIN 3
#define SH_FREE 4
#define SH_F0 5
#define SH_F1 6
#define SH_OBJX 7
#define SH_MAX 8
#define SH_GRID 9
#define SH_CSTRIDE 10
#define SH_MSTRIDE 11
#define SH_END0 12
#define SH_END1 13
#define SH_END2 14
#define SH_END3 15
#define SH_LIST 16

inline int isRun(int c) {
    return c == 1 || c == 2 || c == 3;
}

inline int sprintOf(int t, int run, int v, int firstRun) {
    if (!run) return 0;
    if (v == 1 && t == firstRun) return 0;
    if (v == 2 && t < firstRun + 2) return 0;
    return 1;
}

inline int variantValid(int v, int firstRun, int n) {
    if (v == 1) return firstRun >= 0;
    if (v == 2) return firstRun >= 0 && firstRun + 2 < n;
    return 1;
}

typedef struct {
    float A[MAX_G * MAX_W];
    float B[MAX_G * MAX_W];
    float oA[MAX_G];
    float oB[MAX_G];
    float cs[MAX_G];
    float sn[MAX_G];
    float shiftAcc[MAX_W];
    float shiftNoU[MAX_W];
    float shiftJ[MAX_W];
    float s0[MAX_W];
    int freeList[MAX_G];
    float4 box;
    int n;
    int nw;
    int end0;
    int end1;
    int end2;
    int end3;
    int ng;
    int mainGroup;
    int nfree;
} St;

inline float needsOf(const float* shift, int end0, int end1, int end2, int end3, float4 box, float4* out) {
    float lox = box.x, hix = box.y, loz = box.z, hiz = box.w;
    for (int w = 0; w < end0; w++) hix = fmin(hix, shift[w]);
    for (int w = end0; w < end1; w++) hiz = fmin(hiz, shift[w]);
    for (int w = end1; w < end2; w++) lox = fmax(lox, shift[w]);
    for (int w = end2; w < end3; w++) loz = fmax(loz, shift[w]);
    if (out) *out = (float4)(lox, hix, loz, hiz);
    return fmax(0.0f, fmax(lox - hix, loz - hiz));
}

inline float violAtBelow(const float* shiftNoU, const float* Ag, const float* Bg, float c, float s,
                         int end0, int end1, int end2, int end3, float4 box, float bound) {
    float lox = box.x, hix = box.y;
    for (int w = 0; w < end0; w++) hix = fmin(hix, shiftNoU[w] - Ag[w] * c - Bg[w] * s);
    for (int w = end1; w < end2; w++) lox = fmax(lox, shiftNoU[w] - Ag[w] * c - Bg[w] * s);
    float vx = lox - hix;
    if (vx >= bound) return INFINITY;
    float loz = box.z, hiz = box.w;
    for (int w = end0; w < end1; w++) hiz = fmin(hiz, shiftNoU[w] - Ag[w] * c - Bg[w] * s);
    for (int w = end2; w < end3; w++) loz = fmax(loz, shiftNoU[w] - Ag[w] * c - Bg[w] * s);
    float vz = loz - hiz;
    return fmax(0.0f, fmax(vx, vz));
}

inline void recomputeShift(St* st) {
    int nw = st->nw;
    int ng = st->ng;
    for (int w = 0; w < nw; w++) {
        float s = st->s0[w];
        for (int g = 0; g < ng; g++) s -= st->A[g * MAX_W + w] * st->cs[g] + st->B[g * MAX_W + w] * st->sn[g];
        st->shiftAcc[w] = s;
    }
}

inline float jointCoarse(St* st, float curViol) {
    if (curViol <= 0.0f) return curViol;
    int g1 = st->freeList[0];
    int g2 = st->freeList[1];
    const float* A1 = st->A + g1 * MAX_W;
    const float* B1 = st->B + g1 * MAX_W;
    const float* A2 = st->A + g2 * MAX_W;
    const float* B2 = st->B + g2 * MAX_W;
    int nw = st->nw;
    int e0 = st->end0, e1 = st->end1, e2 = st->end2, e3 = st->end3;
    float4 box = st->box;
    float cs1 = st->cs[g1], sn1 = st->sn[g1], cs2 = st->cs[g2], sn2 = st->sn[g2];
    for (int w = 0; w < nw; w++) {
        st->shiftNoU[w] = st->shiftAcc[w] + A1[w] * cs1 + B1[w] * sn1 + A2[w] * cs2 + B2[w] * sn2;
    }
    float bestV = curViol;
    int bi = -1;
    int bj = -1;
    for (int i = 0; i < UNIT_STEPS && bestV > 0.0f; i++) {
        float c1 = STEP_COS[i];
        float s1 = STEP_SIN[i];
        for (int w = 0; w < nw; w++) st->shiftJ[w] = st->shiftNoU[w] - A1[w] * c1 - B1[w] * s1;
        for (int j = 0; j < UNIT_STEPS && bestV > 0.0f; j++) {
            float v = violAtBelow(st->shiftJ, A2, B2, STEP_COS[j], STEP_SIN[j], e0, e1, e2, e3, box, bestV);
            if (v < bestV) {
                bestV = v;
                bi = i;
                bj = j;
            }
        }
    }
    if (bi < 0) return bestV;
    float nc1 = STEP_COS[bi];
    float ns1 = STEP_SIN[bi];
    float nc2 = STEP_COS[bj];
    float ns2 = STEP_SIN[bj];
    st->cs[g1] = nc1;
    st->sn[g1] = ns1;
    st->cs[g2] = nc2;
    st->sn[g2] = ns2;
    for (int w = 0; w < nw; w++) {
        st->shiftAcc[w] = st->shiftNoU[w] - A1[w] * nc1 - B1[w] * ns1 - A2[w] * nc2 - B2[w] * ns2;
    }
    return bestV;
}

inline int sweepOnce(St* st, int glob, int levels, float* curViol) {
    int moved = 0;
    float viol = *curViol;
    if (viol <= 0.0f) return 0;
    int nw = st->nw;
    int e0 = st->end0, e1 = st->end1, e2 = st->end2, e3 = st->end3;
    float4 box = st->box;
    int maxLevels = levels < UNIT_LEVELS_FINE ? levels : UNIT_LEVELS_FINE;
    for (int fi = 0; fi < st->nfree && viol > 0.0f; fi++) {
        int g = st->freeList[fi];
        const float* Ag = st->A + g * MAX_W;
        const float* Bg = st->B + g * MAX_W;
        float cc = st->cs[g];
        float ss = st->sn[g];
        for (int w = 0; w < nw; w++) st->shiftNoU[w] = st->shiftAcc[w] + Ag[w] * cc + Bg[w] * ss;
        float bestC = cc;
        float bestS = ss;
        float bestV = viol;
        if (glob) {
            for (int kk = 0; kk < UNIT_STEPS && bestV > 0.0f; kk++) {
                float v = violAtBelow(st->shiftNoU, Ag, Bg, STEP_COS[kk], STEP_SIN[kk], e0, e1, e2, e3, box, bestV);
                if (v < bestV) {
                    bestV = v;
                    bestC = STEP_COS[kk];
                    bestS = STEP_SIN[kk];
                }
            }
        }
        for (int level = 0; level < maxLevels && bestV > 0.0f; level++) {
            float centerC = bestC;
            float centerS = bestS;
            int base = level * (2 * UNIT_REFINE + 1);
            for (int j = 0; j <= 2 * UNIT_REFINE && bestV > 0.0f; j++) {
                if (j == UNIT_REFINE) continue;
                float rc = REFINE_COS[base + j];
                float rs = REFINE_SIN[base + j];
                float c = centerC * rc - centerS * rs;
                float s = centerS * rc + centerC * rs;
                float v = violAtBelow(st->shiftNoU, Ag, Bg, c, s, e0, e1, e2, e3, box, bestV);
                if (v < bestV) {
                    bestV = v;
                    bestC = c;
                    bestS = s;
                }
            }
        }
        if (bestC != cc || bestS != ss) {
            moved = 1;
            st->cs[g] = bestC;
            st->sn[g] = bestS;
            for (int w = 0; w < nw; w++) st->shiftAcc[w] = st->shiftNoU[w] - Ag[w] * bestC - Bg[w] * bestS;
            viol = bestV;
        }
    }
    *curViol = viol;
    return moved;
}

inline float solveFrom(St* st, float theta, float startC, float startS, const float* fromCs, const float* fromSn,
                       int glob, int fine) {
    float cT, sT;
    sT = sincos(theta, &cT);
    for (int g = 0; g < st->ng; g++) {
        if (g == st->mainGroup) {
            st->cs[g] = cT;
            st->sn[g] = sT;
        } else if (fromCs) {
            st->cs[g] = fromCs[g];
            st->sn[g] = fromSn[g];
        } else {
            st->cs[g] = startC;
            st->sn[g] = startS;
        }
    }
    recomputeShift(st);
    float viol = needsOf(st->shiftAcc, st->end0, st->end1, st->end2, st->end3, st->box, 0);
    if (viol <= 0.0f) return viol;
    int joint = glob && st->nfree == 2;
    if (joint) viol = jointCoarse(st, viol);
    int levels = fine ? UNIT_LEVELS_FINE : UNIT_LEVELS;
    for (int pass = 0; pass < SWEEP_PASSES && viol > 0.0f; pass++) {
        if (!sweepOnce(st, glob && !joint, levels, &viol)) break;
    }
    return viol;
}

inline void keepFacings(const St* st, float* cs, float* sn) {
    for (int g = 0; g < st->ng; g++) {
        cs[g] = st->cs[g];
        sn[g] = st->sn[g];
    }
}

inline float polish(St* st, float theta, float step, float* bestCs, float* bestSn) {
    float v = solveFrom(st, theta, 0.0f, 0.0f, st->cs, st->sn, 1, 1);
    keepFacings(st, bestCs, bestSn);
    float maxStep = step;
    int trials = 0;
    while (step > THETA_FINE && trials < POLISH_MAX_TRIALS) {
        int moved = 0;
        for (int sign = -1; sign <= 1; sign += 2) {
            float cand = theta + sign * step;
            trials++;
            float cv = solveFrom(st, cand, 0.0f, 0.0f, bestCs, bestSn, 0, 1);
            if (cv < v) {
                v = cv;
                theta = cand;
                keepFacings(st, bestCs, bestSn);
                moved = 1;
                break;
            }
        }
        step = moved ? fmin(maxStep, step * 2.0f) : step * 0.5f;
    }
    solveFrom(st, theta, 0.0f, 0.0f, bestCs, bestSn, 0, 1);
    return theta;
}

inline void accumulate(__global const uchar* c, int v, int firstRun, __global const float* tab,
                       __global const float* coefW, __global const int* groupOf, __global const float* objCoef,
                       int objAxisX, St* st) {
    int n = st->n;
    int nw = st->nw;
    int ng = st->ng;
    int e0 = st->end0, e1 = st->end1, e2 = st->end2, e3 = st->end3;
    for (int g = 0; g < ng; g++) {
        float* Ag = st->A + g * MAX_W;
        float* Bg = st->B + g * MAX_W;
        for (int w = 0; w < nw; w++) {
            Ag[w] = 0.0f;
            Bg[w] = 0.0f;
        }
        st->oA[g] = 0.0f;
        st->oB[g] = 0.0f;
    }
    for (int t = 0; t < n; t++) {
        int cc = c[t];
        int sp = sprintOf(t, isRun(cc), v, firstRun);
        int slot = cc * 4 + sp * 3;
        float gc = tab[(t * SLOTS + slot) * 3];
        float gs = tab[(t * SLOTS + slot) * 3 + 1];
        int g = groupOf[t];
        float* Ag = st->A + g * MAX_W;
        float* Bg = st->B + g * MAX_W;
        __global const float* row = coefW + t * nw;
        for (int w = 0; w < e0; w++) {
            float cf = row[w];
            Ag[w] += cf * gc;
            Bg[w] += cf * gs;
        }
        for (int w = e0; w < e1; w++) {
            float cf = row[w];
            Ag[w] -= cf * gs;
            Bg[w] += cf * gc;
        }
        for (int w = e1; w < e2; w++) {
            float cf = row[w];
            Ag[w] += cf * gc;
            Bg[w] += cf * gs;
        }
        for (int w = e2; w < e3; w++) {
            float cf = row[w];
            Ag[w] -= cf * gs;
            Bg[w] += cf * gc;
        }
        float oc = objCoef[t];
        if (objAxisX) {
            st->oA[g] += oc * gc;
            st->oB[g] += oc * gs;
        } else {
            st->oA[g] -= oc * gs;
            st->oB[g] += oc * gc;
        }
    }
}

inline void loadShape(__global const int* shape, __global const float* shift0, St* st) {
    st->n = shape[SH_N];
    st->nw = shape[SH_W];
    st->end0 = shape[SH_END0];
    st->end1 = shape[SH_END1];
    st->end2 = shape[SH_END2];
    st->end3 = shape[SH_END3];
    st->ng = shape[SH_G];
    st->mainGroup = shape[SH_MAIN];
    st->nfree = shape[SH_FREE];
    for (int i = 0; i < MAX_G; i++) st->freeList[i] = i < st->nfree ? shape[SH_LIST + i] : -1;
    for (int w = 0; w < st->nw; w++) st->s0[w] = shift0[w];
}

__kernel void disk(const int count, __global const int* shape, __global const uchar* combos, __global const float* tab,
                   __global const float* coefW, __global const float* shift0, __global const int* groupOf,
                   __global const float* params, __global const float* cosG, __global const float* sinG,
                   __global float* outViol, __global float* outTheta) {
    int gid = get_global_id(0);
    if (gid >= count * 3) return;
    int n = shape[SH_N];
    int nw = shape[SH_W];
    int e0 = shape[SH_END0];
    int e1 = shape[SH_END1];
    int e2 = shape[SH_END2];
    int e3 = shape[SH_END3];
    int mainGroup = shape[SH_MAIN];
    int grid = shape[SH_GRID];
    int cstride = shape[SH_CSTRIDE];
    int mstride = shape[SH_MSTRIDE];
    int si = gid / 3;
    int v = gid - si * 3;
    __global const uchar* c = combos + (size_t) si * n;
    int firstRun = -1;
    for (int t = 0; t < n; t++) {
        if (isRun(c[t])) {
            firstRun = t;
            break;
        }
    }
    if (!variantValid(v, firstRun, n)) {
        outViol[gid] = INFINITY;
        outTheta[gid] = 0.0f;
        return;
    }
    float Am[MAX_W];
    float Bm[MAX_W];
    float Sl[MAX_W];
    for (int w = 0; w < nw; w++) {
        Am[w] = 0.0f;
        Bm[w] = 0.0f;
        Sl[w] = 0.0f;
    }
    for (int t = 0; t < n; t++) {
        int cc = c[t];
        int sp = sprintOf(t, isRun(cc), v, firstRun);
        int slot = cc * 4 + sp * 3;
        float gc = tab[(t * SLOTS + slot) * 3];
        float gs = tab[(t * SLOTS + slot) * 3 + 1];
        float mg = tab[(t * SLOTS + slot) * 3 + 2];
        __global const float* row = coefW + t * nw;
        if (groupOf[t] == mainGroup) {
            for (int w = 0; w < e0; w++) {
                float cf = row[w];
                Am[w] += cf * gc;
                Bm[w] += cf * gs;
            }
            for (int w = e0; w < e1; w++) {
                float cf = row[w];
                Am[w] -= cf * gs;
                Bm[w] += cf * gc;
            }
            for (int w = e1; w < e2; w++) {
                float cf = row[w];
                Am[w] += cf * gc;
                Bm[w] += cf * gs;
            }
            for (int w = e2; w < e3; w++) {
                float cf = row[w];
                Am[w] -= cf * gs;
                Bm[w] += cf * gc;
            }
        } else {
            for (int w = 0; w < nw; w++) Sl[w] += fabs(row[w]) * mg;
        }
    }
    float netS[MAX_W];
    for (int w = 0; w < e1; w++) netS[w] = shift0[w] + Sl[w];
    for (int w = e1; w < e3; w++) netS[w] = shift0[w] - Sl[w];

    float4 box = (float4)(params[0], params[1], params[2], params[3]);
    float earlyOut = params[7];
    float minV = INFINITY;
    int minC = -1;
    for (int pass = 0; pass < 3; pass++) {
        int lo, hi, stride, center;
        if (pass == 0) {
            lo = 0;
            hi = grid - 1;
            stride = cstride;
            center = 0;
        } else if (pass == 1) {
            if (minV > earlyOut) break;
            center = minC;
            lo = -cstride;
            hi = cstride;
            stride = mstride;
        } else {
            center = minC;
            lo = -mstride;
            hi = mstride;
            stride = 1;
        }
        for (int d = lo; d <= hi; d += stride) {
            int g = ((center + d) % grid + grid) % grid;
            float cg = cosG[g];
            float sg = sinG[g];
            float lox = box.x, hix = box.y;
            for (int w = 0; w < e0; w++) hix = fmin(hix, netS[w] - (Am[w] * cg + Bm[w] * sg));
            for (int w = e1; w < e2; w++) lox = fmax(lox, netS[w] - (Am[w] * cg + Bm[w] * sg));
            float vx = lox - hix;
            if (vx > minV) continue;
            float loz = box.z, hiz = box.w;
            for (int w = e0; w < e1; w++) hiz = fmin(hiz, netS[w] - (Am[w] * cg + Bm[w] * sg));
            for (int w = e2; w < e3; w++) loz = fmax(loz, netS[w] - (Am[w] * cg + Bm[w] * sg));
            float vv = fmax(vx, loz - hiz);
            if (vv < minV || (vv == minV && g < minC)) {
                minV = vv;
                minC = g;
            }
        }
    }
    outViol[gid] = minV;
    outTheta[gid] = -PI_F + minC * (TWO_PI_F / grid);
}

__kernel void screen(const int m, __global const int* shape, __global const int* idx, __global const uchar* combos,
                     __global const float* tab, __global const float* coefW, __global const float* shift0,
                     __global const int* groupOf, __global const float* objCoef, __global const float* params,
                     __global const float* diskTheta, __global float* outViol, __global float* outTheta,
                     __global float* outObj) {
    int i = get_global_id(0);
    if (i >= m) return;
    int gid = idx[i];
    int si = gid / 3;
    int v = gid - si * 3;
    St st;
    st.box = (float4)(params[0], params[1], params[2], params[3]);
    loadShape(shape, shift0, &st);
    int n = st.n;
    int ng = st.ng;
    int objAxisX = shape[SH_OBJX];
    int maximize = shape[SH_MAX];
    __global const uchar* c = combos + (size_t) si * n;
    int firstRun = -1;
    for (int t = 0; t < n; t++) {
        if (isRun(c[t])) {
            firstRun = t;
            break;
        }
    }
    accumulate(c, v, firstRun, tab, coefW, groupOf, objCoef, objAxisX, &st);

    float coarse = TWO_PI_F / REF;
    float refRad = diskTheta[gid];
    int cells = st.nfree > 1 ? WINDOW_CELLS_MULTI : WINDOW_CELLS;
    int count = 1 + 2 * cells;
    float thetas[MAX_THETAS];
    float coarseV[MAX_THETAS];
    float coarseCs[MAX_THETAS * MAX_G];
    float coarseSn[MAX_THETAS * MAX_G];
    int done[MAX_THETAS];
    thetas[0] = refRad;
    for (int w = 1; w <= cells; w++) {
        thetas[2 * w - 1] = refRad - w * coarse;
        thetas[2 * w] = refRad + w * coarse;
    }
    for (int k = 0; k < count; k++) {
        float theta = thetas[k];
        float best = INFINITY;
        int from = -1;
        float bestDist = INFINITY;
        for (int j = 0; j < k; j++) {
            float dist = fabs(thetas[j] - theta);
            if (dist < bestDist) {
                bestDist = dist;
                from = j;
            }
        }
        if (from < 0) {
            int restarts = st.nfree == 2 ? 1 : 4;
            for (int o = 0; o < restarts; o++) {
                float off = RESTART_OFF[o];
                float cO, sO;
                sO = sincos(theta + off, &cO);
                float vv = solveFrom(&st, theta, cO, sO, 0, 0, 1, 0);
                if (vv < best) {
                    best = vv;
                    keepFacings(&st, coarseCs + k * MAX_G, coarseSn + k * MAX_G);
                }
            }
        } else {
            best = solveFrom(&st, theta, 0.0f, 0.0f, coarseCs + from * MAX_G, coarseSn + from * MAX_G, 0, 0);
            keepFacings(&st, coarseCs + k * MAX_G, coarseSn + k * MAX_G);
            if (k % RESTART_EVERY == 0) {
                float cT, sT;
                sT = sincos(theta, &cT);
                float vv = solveFrom(&st, theta, cT, sT, 0, 0, 1, 0);
                if (vv < best) {
                    best = vv;
                    keepFacings(&st, coarseCs + k * MAX_G, coarseSn + k * MAX_G);
                }
            }
        }
        coarseV[k] = best;
        done[k] = 0;
    }

    float coarseBest = INFINITY;
    int coarseK = 0;
    for (int k = 0; k < count; k++) {
        if (coarseV[k] < coarseBest) {
            coarseBest = coarseV[k];
            coarseK = k;
        }
    }
    if (coarseBest > COARSE_CUT) {
        outViol[i] = coarseBest;
        float th0 = thetas[coarseK];
        while (th0 > PI_F) th0 -= TWO_PI_F;
        while (th0 < -PI_F) th0 += TWO_PI_F;
        outTheta[i] = th0;
        outObj[i] = params[4];
        return;
    }
    float bestAll = INFINITY;
    float bestTheta = refRad;
    int any = 0;
    float winCs[MAX_G];
    float winSn[MAX_G];
    float bestCs[MAX_G];
    float bestSn[MAX_G];
    for (int r = 0; r < REFINE_BEST; r++) {
        int bk = -1;
        float bv = INFINITY;
        for (int k = 0; k < count; k++) {
            if (!done[k] && coarseV[k] < bv) {
                bv = coarseV[k];
                bk = k;
            }
        }
        if (bk < 0) break;
        done[bk] = 1;
        float theta = thetas[bk];
        float vv = solveFrom(&st, theta, 0.0f, 0.0f, coarseCs + bk * MAX_G, coarseSn + bk * MAX_G, 1, 0);
        keepFacings(&st, bestCs, bestSn);
        float step = coarse * 0.5f;
        for (int level = 0; level < THETA_LEVELS; level++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                float cand = theta + sign * step;
                float cv = solveFrom(&st, cand, 0.0f, 0.0f, bestCs, bestSn, 0, 0);
                if (cv < vv) {
                    vv = cv;
                    theta = cand;
                    keepFacings(&st, bestCs, bestSn);
                    break;
                }
            }
            step *= 0.5f;
        }
        if (vv < bestAll) {
            bestAll = vv;
            bestTheta = theta;
            for (int g = 0; g < ng; g++) {
                winCs[g] = bestCs[g];
                winSn[g] = bestSn[g];
            }
            any = 1;
        }
    }
    if (!any) {
        float cT, sT;
        sT = sincos(bestTheta, &cT);
        solveFrom(&st, bestTheta, cT, sT, 0, 0, 1, 0);
        keepFacings(&st, winCs, winSn);
    }
    for (int g = 0; g < ng; g++) {
        st.cs[g] = winCs[g];
        st.sn[g] = winSn[g];
    }
    float viol;
    if (bestAll <= POLISH_MAX_DEFICIT) {
        bestTheta = polish(&st, bestTheta, coarse / 32.0f, bestCs, bestSn);
    } else {
        solveFrom(&st, bestTheta, 0.0f, 0.0f, winCs, winSn, 0, 0);
    }
    float4 needs;
    viol = needsOf(st.shiftAcc, st.end0, st.end1, st.end2, st.end3, st.box, &needs);
    float dp;
    if (maximize) dp = objAxisX ? needs.y : needs.w;
    else dp = objAxisX ? needs.x : needs.z;
    if (viol > 0.0f) dp = 0.0f;
    float obj = params[4];
    for (int g = 0; g < ng; g++) obj += st.oA[g] * st.cs[g] + st.oB[g] * st.sn[g];
    obj += dp;
    outViol[i] = viol;
    float th = bestTheta;
    while (th > PI_F) th -= TWO_PI_F;
    while (th < -PI_F) th += TWO_PI_F;
    outTheta[i] = th;
    outObj[i] = obj;
}
