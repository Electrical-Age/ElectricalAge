/*
 * Janet itself, and what Probe needs from its inside: this file includes the amalgamation, as finding a program's
 * functions means walking Janet's heap, which janet.h doesn't show. Breakpoints are Janet's own (a bit on an
 * instruction). debug/break finds one function's closest place; a line may be in several (a program run twice).
 */
#include "../build/janet.c"

/* A program's source, from a disk ("A:/x.janet"), not the ROM's own ("ea.janet"). */
static int disk_source(const uint8_t *s) {
    return strstr((const char *) s, ":/") != NULL;
}

static int line_wanted(JanetView lines, int32_t line) {
    for (int32_t i = 0; i < lines.len; i++)
        if (janet_checkint(lines.items[i]) && janet_unwrap_integer(lines.items[i]) == line) return 1;
    return 0;
}

JANET_FN(cfun_line_breaks, "(ea/line-breaks source lines on)",
         "Set (or clear) a breakpoint where each of these lines begins, in every function compiled from source; nil "
         "source: every function from a disk; nil lines: every line. Returns how many places.") {
    janet_fixarity(argc, 3);
    const uint8_t *source = janet_checktype(argv[0], JANET_NIL) ? NULL : janet_getstring(argv, 0);
    int every = janet_checktype(argv[1], JANET_NIL);
    JanetView lines = {NULL, 0};
    if (!every) lines = janet_getindexed(argv, 1);
    int on = janet_truthy(argv[2]);
    int32_t n = 0;
    for (JanetGCObject *o = janet_vm.blocks; o; o = o->data.next) {
        if ((o->flags & JANET_MEM_TYPEBITS) != JANET_MEMORY_FUNCDEF) continue;
        JanetFuncDef *def = (JanetFuncDef *) o;
        if (!def->sourcemap || !def->source) continue;
        if (source ? janet_string_compare(source, def->source) != 0 : !disk_source(def->source)) continue;
        for (int32_t i = 0; i < def->bytecode_length; i++) {
            int32_t line = def->sourcemap[i].line;
            if (i > 0 && def->sourcemap[i - 1].line == line) continue;
            /* (a function's last return is mapped to its first line: a step isn't sent back there) */
            uint32_t op = def->bytecode[i] & 0x7F;
            if (i > 0 && (op == JOP_RETURN || op == JOP_RETURN_NIL) && line < def->sourcemap[i - 1].line) continue;
            if (!every && !line_wanted(lines, line)) continue;
            if (on) janet_debug_break(def, i);
            else janet_debug_unbreak(def, i);
            n++;
        }
    }
    return janet_wrap_integer(n);
}

JANET_FN(cfun_where, "(ea/where fiber)",
         "Where a task stands, in the innermost fiber it runs: [source line depth], or nil if it hasn't begun or is over.") {
    janet_fixarity(argc, 1);
    int32_t depth = 1;
    JanetStackFrame *top = NULL;
    for (JanetFiber *f = janet_getfiber(argv, 0); f; f = f->child) {
        depth--;   /* (a try's or with's body is a fiber of its own, but no deeper to who reads the source) */
        for (int32_t i = f->frame, first = 1; i > 0; first = 0) {
            JanetStackFrame *s = janet_stack_frame(f->data + i);
            if (first) top = s;
            depth++;
            i = s->prevframe;
        }
    }
    if (!top) return janet_wrap_nil();
    Janet t[3] = {janet_wrap_nil(), janet_wrap_integer(0), janet_wrap_integer(depth)};
    if (top->func && top->func->def->source) {
        JanetFuncDef *def = top->func->def;
        t[0] = janet_wrap_string(def->source);
        int32_t pc = (int32_t) (top->pc - def->bytecode);
        if (def->sourcemap && pc >= 0 && pc < def->bytecode_length) t[1] = janet_wrap_integer(def->sourcemap[pc].line);
    }
    return janet_wrap_tuple(janet_tuple_n(t, 3));
}

extern const char ea_probe_src[];

JANET_FN(cfun_probe_source, "(ea/probe-source)", "Probe's own source, from the ROM (compiled when it is first opened).") {
    janet_fixarity(argc, 0);
    (void) argv;
    return janet_cstringv(ea_probe_src);
}

void ea_register_debug(JanetTable *env) {
    JanetRegExt fns[] = {JANET_REG("ea/line-breaks", cfun_line_breaks), JANET_REG("ea/where", cfun_where),
                         JANET_REG("ea/probe-source", cfun_probe_source), JANET_REG_END};
    janet_cfuns_ext(env, "ea", fns);
}
