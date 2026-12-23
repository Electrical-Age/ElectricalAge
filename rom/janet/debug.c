/*
 * Janet itself, and what Probe needs from its inside: this file includes the amalgamation, as finding a program's
 * functions means walking Janet's heap, which janet.h doesn't show. Breakpoints are Janet's own (a bit on an
 * instruction). debug/break finds one function's closest place; a line may be in several (a program run twice).
 */
struct JanetFiber;
static int ea_may_stop(struct JanetFiber *fiber);
#include "../build/janet.c"

JanetFiber *ea_task;   /* the task the scheduler runs (ea/run), or NULL */

/*
 * Whether a breakpoint may stop here (the interpreter asks, patched in by rom/Makefile): only in a task, where every
 * call on the way is Janet's own. In the scheduler (a bus/on test) the stop would end the computer; in a function
 * called from C (string/replace, a macro being expanded) Janet makes an error of it, and a fiber that takes debug
 * signals itself keeps it (import ends the file there). In those the line just runs.
 */
static int ea_may_stop(struct JanetFiber *fiber) {
    for (JanetFiber *f = ea_task; f; f = f->child) {
        if (f != ea_task && (f->flags & JANET_FIBER_MASK_DEBUG)) return 0;
        for (int32_t i = f->frame; i > 0;) {
            JanetStackFrame *s = janet_stack_frame(f->data + i);
            if ((s->flags & JANET_STACKFRAME_ENTRANCE) && s->prevframe > 0) return 0;   /* (janet_call's) */
            i = s->prevframe;
        }
        if (f == fiber) return 1;
    }
    return 0;
}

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

/* A loop whose body makes closures, which Janet compiles as a function called "while" that calls itself. */
static int is_loop(JanetFuncDef *def) {
    return def && def->name && janet_cstrcmp(def->name, "while") == 0;
}

JANET_FN(cfun_where, "(ea/where fiber)",
         "Where a task stands on a disk's source, its innermost call there: [source line depth owner function], or nil. "
         "The body of a try, a with or a loop may be a function of its own, but counts as its owner's, no deeper; a "
         "tail call takes the depth of the call it ends, with an owner of its own; what the ROM calls has none.") {
    janet_fixarity(argc, 1);
    int32_t depth = 0, found_depth = 0;
    JanetFuncDef *owner = NULL, *found_owner = NULL;   /* (owner, depth: the call's before, from the outermost in) */
    JanetStackFrame *found = NULL;
    for (JanetFiber *f = janet_getfiber(argv, 0); f; f = f->child) {
        int32_t n = 0;
        for (int32_t i = f->frame; i > 0; i = janet_stack_frame(f->data + i)->prevframe) n++;
        JanetStackFrame **calls = janet_smalloc(sizeof(JanetStackFrame *) * (n + 1));
        for (int32_t i = f->frame, k = n; i > 0; i = calls[k]->prevframe) calls[--k] = janet_stack_frame(f->data + i);
        for (int32_t k = 0; k < n; k++) {
            JanetFuncDef *def = calls[k]->func ? calls[k]->func->def : NULL;
            int tail = calls[k]->flags & JANET_STACKFRAME_TAILCALL;
            int body = depth > 0 && (is_loop(def) || (k == 0 && !tail));
            if (!body) {
                JanetFunction *by = k > 0 ? calls[k - 1]->func : NULL;
                owner = tail || (by && by->def->source && disk_source(by->def->source)) ? def : NULL;
            }
            if (!body) depth++;
            if (def && def->source && disk_source(def->source)) {
                found = calls[k];
                found_depth = depth;
                found_owner = owner;
            }
        }
        janet_sfree(calls);
    }
    if (!found) return janet_wrap_nil();
    JanetFuncDef *def = found->func->def;
    int32_t pc = (int32_t) (found->pc - def->bytecode);
    int32_t line = def->sourcemap && pc >= 0 && pc < def->bytecode_length ? def->sourcemap[pc].line : 0;
    Janet t[5] = {janet_wrap_string(def->source), janet_wrap_integer(line), janet_wrap_integer(found_depth),
                  janet_wrap_pointer(found_owner), janet_wrap_pointer(def)};
    return janet_wrap_tuple(janet_tuple_n(t, 5));
}

extern const char ea_probe_src[];

JANET_FN(cfun_probe_source, "(ea/probe-source)", "Probe's own source, from the ROM (compiled when it is first opened).") {
    janet_fixarity(argc, 0);
    (void) argv;
    return janet_cstringv(ea_probe_src);
}

JANET_FN(cfun_trim, "(ea/trim)",
         "Free the local names and line numbers, which debuggers and stack traces show, of every function made so "
         "far: at boot, Janet's own and the stdlib's (259 KB, a third of what a two-chip computer had free).") {
    janet_fixarity(argc, 0);
    (void) argv;
    for (JanetGCObject *o = janet_vm.blocks; o; o = o->data.next) {
        if ((o->flags & JANET_MEM_TYPEBITS) != JANET_MEMORY_FUNCDEF) continue;
        JanetFuncDef *def = (JanetFuncDef *) o;
        janet_free(def->symbolmap);
        def->symbolmap = NULL;
        def->symbolmap_length = 0;
        janet_free(def->sourcemap);
        def->sourcemap = NULL;
        def->flags &= ~(JANET_FUNCDEF_FLAG_HASSOURCEMAP | JANET_FUNCDEF_FLAG_HASSYMBOLMAP);   /* (marshal goes by these) */
    }
    return janet_wrap_nil();
}

void ea_register_debug(JanetTable *env) {
    JanetRegExt fns[] = {JANET_REG("ea/line-breaks", cfun_line_breaks), JANET_REG("ea/where", cfun_where),
                         JANET_REG("ea/probe-source", cfun_probe_source), JANET_REG("ea/trim", cfun_trim), JANET_REG_END};
    janet_cfuns_ext(env, "ea", fns);
}
