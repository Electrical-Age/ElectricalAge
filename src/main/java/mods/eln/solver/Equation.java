package mods.eln.solver;

import mods.eln.Eln;
import mods.eln.misc.FunctionTable;
import mods.eln.misc.INBTTReady;
import mods.eln.sim.IProcess;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

public class Equation implements IValue, INBTTReady {

    LinkedList<String> stringList = new LinkedList<String>();

    ArrayList<INBTTReady> nbtList = new ArrayList<INBTTReady>();

    static final HashMap<Integer, ArrayList<IOperatorMapper>> staticOperatorList;
    HashMap<Integer, ArrayList<IOperatorMapper>> operatorList;

    static final String staticSeparatorList;
    String separatorList;

    int iterationLimit;
    ArrayList<ISymbole> symbolList;

    IValue root;

    ArrayList<IProcess> processList = new ArrayList<IProcess>();

    int operatorCount; // Juste a counter for fun

    static {
        staticSeparatorList = "+-*&|/^,()<>=!";
        staticOperatorList = new HashMap<Integer, ArrayList<IOperatorMapper>>();

        int priority = 0;
        {
            ArrayList<IOperatorMapper> list = new ArrayList<IOperatorMapper>();
            list.add(new OperatorMapperFunc("min", 2, Min.class));
            list.add(new OperatorMapperFunc("max", 2, Max.class));
            list.add(new OperatorMapperFunc("sin", 1, Sin.class));
            list.add(new OperatorMapperFunc("cos", 1, Cos.class));
            list.add(new OperatorMapperFunc("asin", 1, Asin.class));
            list.add(new OperatorMapperFunc("acos", 1, Acos.class));
            list.add(new OperatorMapperFunc("abs", 1, Abs.class));
            list.add(new OperatorMapperFunc("ramp", 1, Ramp.class));
            list.add(new OperatorMapperFunc("integrate", 2, Integrator.class));
            list.add(new OperatorMapperFunc("integrate", 3, IntegratorMinMax.class));
            list.add(new OperatorMapperFunc("derivate", 1, Derivator.class));
            list.add(new OperatorMapperFunc("pow", 2, Pow.class));
            list.add(new OperatorMapperFunc("pid", 5, Pid.class));
            list.add(new OperatorMapperFunc("pid", 7, PidMinMax.class));
            list.add(new OperatorMapperFunc("batteryCharge", 1, BatteryCharge.class));
            list.add(new OperatorMapperFunc("rs", 2, Rs.class));
            list.add(new OperatorMapperFunc("rc", 2, RC.class));
            list.add(new OperatorMapperFunc("if", 3, If.class));
            list.add(new OperatorMapperFunc("scale", 5, Scale.class));
            list.add(new OperatorMapperBracket());
            staticOperatorList.put(priority++, list);
        }
        {
            ArrayList<IOperatorMapper> list = new ArrayList<IOperatorMapper>();
            staticOperatorList.put(priority++, list);
        }
        {
            ArrayList<IOperatorMapper> list = new ArrayList<IOperatorMapper>();
            list.add(new OperatorMapperA("-", Inv.class));
            list.add(new OperatorMapperA("!", Not.class));
            list.add(new OperatorMapperAB("*", Mul.class));
            list.add(new OperatorMapperAB("/", Div.class));
            staticOperatorList.put(priority++, list);
        }
        {
            ArrayList<IOperatorMapper> list = new ArrayList<IOperatorMapper>();
            list.add(new OperatorMapperAB("+", Add.class));
            list.add(new OperatorMapperAB("-", Sub.class));
            staticOperatorList.put(priority++, list);
        }
        {
            ArrayList<IOperatorMapper> list = new ArrayList<IOperatorMapper>();
            list.add(new OperatorMapperAB(">", Bigger.class));
            list.add(new OperatorMapperAB("<", Smaller.class));
            staticOperatorList.put(priority++, list);
        }
        {
            ArrayList<IOperatorMapper> list = new ArrayList<IOperatorMapper>();
            list.add(new OperatorMapperAB("=", Eguals.class));
            list.add(new OperatorMapperAB("^", NotEguals.class));
            list.add(new OperatorMapperAB("&", And.class));
            list.add(new OperatorMapperAB("|", Or.class));
            staticOperatorList.put(priority++, list);
        }
    }

    public Equation() {
        operatorList = new HashMap<Integer, ArrayList<IOperatorMapper>>();
        separatorList = "";
        symbolList = new ArrayList<ISymbole>();
    }

    public void setUpDefaultOperatorAndMapper() {
        operatorList.putAll(staticOperatorList);
        separatorList += staticSeparatorList;
    }

    public void addMapper(int priority, IOperatorMapper mapper) {
        ArrayList<IOperatorMapper> list = operatorList.get(priority);
        if (list == null) {
            list = new ArrayList<IOperatorMapper>();
            operatorList.put(priority, list);
        }
        list.add(mapper);
    }

    public void setIterationLimit(int iterationLimit) {
        this.iterationLimit = iterationLimit;
    }

    public void addSymbol(ArrayList<ISymbole> symbolList) {
        this.symbolList.addAll(symbolList);
    }

    /**
     * The 1.12 reducer (before 2026-10-30), kept only to tell in which order it made an old program's stateful
     * functions: their saved state is numbered in that order (ProgramUpgrade re-numbers it). Records, for each stateful
     * function it makes, "name#k" (the k-th call of that name in the text).
     */
    void preProcessLegacy(String exp, List<String> statefulOrder) {
        java.util.IdentityHashMap<String, String> tags = new java.util.IdentityHashMap<>();
        java.util.Map<String, Integer> seen = new HashMap<>();
        int idx;
        exp = exp.replace(" ", "");

        stringList.clear();
        LinkedList<Object> list = new LinkedList<Object>();
        String stack = "";
        idx = 0;
        while (idx != exp.length()) {
            if (separatorList.contains(exp.subSequence(idx, idx + 1))) {
                if (stack != "") {
                    list.add(stack);
                    stringList.add(stack);
                    stack = "";
                }
                list.add(exp.substring(idx, idx + 1));

            } else {
                stack += exp.charAt(idx);
            }

            idx++;
        }
        if (stack != "") {
            list.add(stack);
            stringList.add(stack);
        }
        for (Object o : list)
            if (o instanceof String t && FUNCTIONS.containsKey(t)) {
                int k = seen.merge(t, 1, Integer::sum) - 1;
                tags.put(t, t + "#" + k);
            }

        int depthMax = getDepthMax(list);
        int depth;
        // Double str
        {
            idx = 0;
            Iterator<Object> i = list.iterator();
            while (i.hasNext()) {
                Object o = i.next();
                if (o instanceof String) {
                    String str = (String) o;
                    boolean find = false;
                    if (!find)
                        for (ISymbole s : symbolList) {
                            if (s.getName().equals(str)) {
                                list.set(idx, s);
                                find = true;
                            }
                        }
                    if (!find)
                        try {
                            double value = Double.parseDouble(str);
                            list.set(idx, new Constant(value));
                            find = true;
                        } catch (NumberFormatException e) {
                        }
                    if (!find) {
                        if (str.equals("PI") || str.equals("pi")) {
                            list.set(idx, new Constant(Math.PI));
                        }
                    }
                }
                idx++;
            }
        }

        int priority = -1;

        while (list.size() > 1 && iterationLimit != 0) {
            iterationLimit--;
            IValue a, b;
            idx = 0;
            depth = 0;
            Iterator<Object> i = list.iterator();
            priority++;
            while (i.hasNext()) {
                Object o = i.next();
                if (o instanceof String) {
                    String str = (String) o;

                    if (operatorList.containsKey(priority)) {
                        int depthDelta = depth - depthMax;
                        boolean resetPriority = false;
                        for (IOperatorMapper mapper : operatorList.get(priority)) {
                            IOperator operator;
                            if ((operator = mapper.newOperator(str, depthDelta, list, idx)) != null) {
                                if (operator instanceof IProcess)
                                    processList.add((IProcess) operator);
                                if (operator instanceof INBTTReady) {
                                    nbtList.add((INBTTReady) operator);
                                    if (tags.containsKey(str)) statefulOrder.add(tags.get(str));
                                }
                                operatorCount += operator.getRedstoneCost();
                                resetPriority = true;
                                break;
                            }
                        }
                        if (resetPriority) {
                            depthMax = getDepthMax(list);
                            priority = -1;
                            break;
                        }
                    }

                    if (str.equals("("))
                        depth++;
                    if (str.equals(")"))
                        depth--;
                }

                idx++;
            }
        }

        if (list.size() == 1) {
            if (list.get(0) instanceof IValue) {
                root = (IValue) list.get(0);
            } else
                root = null;
        }
    }

    /** The order 1.12's reducer made an expression's stateful functions in ("name#k", the k-th call of the name). */
    public static List<String> legacyStatefulOrder(String exp) {
        Equation e = new Equation();
        e.operatorList.putAll(staticOperatorList);
        e.separatorList = staticSeparatorList;
        e.setIterationLimit(100);
        // every other name as a symbol (the program's inputs and components; only the order matters here)
        for (String t : tokenize(exp))
            if (Character.isLetter(t.charAt(0)) && !FUNCTIONS.containsKey(t) && !t.equals("pi") && !t.equals("PI"))
                e.symbolList.add(new ISymbole() {
                    public double getValue() {
                        return 0;
                    }

                    public String getName() {
                        return t;
                    }
                });
        List<String> out = new ArrayList<>();
        e.preProcessLegacy(exp, out);
        return out;
    }

    /** The functions: name -> argument count -> class. */
    static final java.util.Map<String, java.util.Map<Integer, Class<? extends IOperator>>> FUNCTIONS = new HashMap<>();

    static void fn(String name, int args, Class<? extends IOperator> c) {
        FUNCTIONS.computeIfAbsent(name, k -> new HashMap<>()).put(args, c);
    }

    static {
        fn("min", 2, Min.class);
        fn("max", 2, Max.class);
        fn("sin", 1, Sin.class);
        fn("cos", 1, Cos.class);
        fn("asin", 1, Asin.class);
        fn("acos", 1, Acos.class);
        fn("abs", 1, Abs.class);
        fn("ramp", 1, Ramp.class);
        fn("integrate", 2, Integrator.class);
        fn("integrate", 3, IntegratorMinMax.class);
        fn("derivate", 1, Derivator.class);
        fn("pow", 2, Pow.class);
        fn("pid", 5, Pid.class);
        fn("pid", 7, PidMinMax.class);
        fn("batteryCharge", 1, BatteryCharge.class);
        fn("rs", 2, Rs.class);
        fn("rc", 2, RC.class);
        fn("if", 3, If.class);
        fn("scale", 5, Scale.class);
    }

    /** Is name a function that keeps state (numbered in its saved state)? */
    public static boolean stateful(String name) {
        var forms = FUNCTIONS.get(name);
        if (forms == null) return false;
        for (var c : forms.values()) if (INBTTReady.class.isAssignableFrom(c)) return true;
        return false;
    }

    /**
     * Compile an expression (Baughn 2026-10-30, board #45): the usual order, ^ (power, right to left) before unary -,
     * before * /, before + -, before the comparisons (> < >= <= == !=), before !, before &, before |; brackets and
     * function calls. Stateful functions are numbered in the order they appear in the text (their saved state).
     */
    public void preProcess(String exp) {
        stringList.clear();
        root = null;
        List<String> tokens = tokenize(exp);
        if (tokens == null || tokens.size() > 2000) return;
        for (String t : tokens) if (!OPERATOR_TOKENS.contains(t) && !t.equals("(") && !t.equals(")") && !t.equals(",")) stringList.add(t);
        Parser p = new Parser(tokens);
        try {
            IValue v = p.or();
            if (p.i != tokens.size()) return;
            for (INBTTReady n : p.slots) if (n == null) return;
            nbtList.addAll(p.slots);
            root = v;
        } catch (IllegalArgumentException e) {
            root = null;
        }
    }

    static final java.util.Set<String> OPERATOR_TOKENS = java.util.Set.of("+", "-", "*", "/", "^", "&", "|", "!", ">", "<", ">=", "<=", "==", "!=", "=");

    /** Words (names, numbers) and operators; two-character operators kept whole. Null if a character is unknown. */
    static List<String> tokenize(String exp) {
        List<String> out = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < exp.length(); i++) {
            char c = exp.charAt(i);
            boolean sep = "+-*&|/^,()<>=!".indexOf(c) >= 0 && !exponentSign(exp, i, word);
            if (!sep && !Character.isWhitespace(c)) {
                word.append(c);
                continue;
            }
            if (word.length() > 0) {
                out.add(word.toString());
                word.setLength(0);
            }
            if (!sep) continue;
            if (i + 1 < exp.length() && exp.charAt(i + 1) == '=' && "<>=!".indexOf(c) >= 0) {
                out.add(c + "=");
                i++;
            } else out.add(String.valueOf(c));
        }
        if (word.length() > 0) out.add(word.toString());
        return out;
    }

    /** Is the character at i the sign of a number's exponent (1e-3, 2.5E+4), word being what came before it? */
    static boolean exponentSign(String exp, int i, CharSequence word) {
        char c = exp.charAt(i);
        return (c == '-' || c == '+') && i + 1 < exp.length() && Character.isDigit(exp.charAt(i + 1))
            && MANTISSA.matcher(word).matches();
    }

    static final java.util.regex.Pattern MANTISSA = java.util.regex.Pattern.compile("(\\d+\\.?\\d*|\\.\\d+)[eE]");

    /** Recursive descent over the tokens; throws IllegalArgumentException where the text isn't an expression. */
    final class Parser {
        final List<String> t;
        int i, depth;
        final ArrayList<INBTTReady> slots = new ArrayList<>();

        Parser(List<String> t) {
            this.t = t;
        }

        String peek() {
            return i < t.size() ? t.get(i) : "";
        }

        boolean take(String s) {
            if (!peek().equals(s)) return false;
            i++;
            return true;
        }

        IValue op(IOperator o, IValue... args) {
            o.setOperator(args);
            operatorCount += o.getRedstoneCost();
            if (o instanceof IProcess pr) processList.add(pr);
            return o;
        }

        IValue or() {
            if (++depth > 100) throw new IllegalArgumentException("too deep");
            IValue a = and();
            while (take("|")) a = op(new Or(), a, and());
            depth--;
            return a;
        }

        IValue and() {
            IValue a = not();
            while (take("&")) a = op(new And(), a, not());
            return a;
        }

        IValue not() {
            if (take("!")) return op(new Not(), not());
            return cmp();
        }

        IValue cmp() {
            IValue a = add();
            while (true) {
                if (take(">")) a = op(new Bigger(), a, add());
                else if (take("<")) a = op(new Smaller(), a, add());
                else if (take(">=")) a = op(new BiggerOrEqual(), a, add());
                else if (take("<=")) a = op(new SmallerOrEqual(), a, add());
                else if (take("==")) a = op(new Equal(), a, add());
                else if (take("!=")) a = op(new NotEqual(), a, add());
                else return a;
            }
        }

        IValue add() {
            IValue a = mul();
            while (true) {
                if (take("+")) a = op(new Add(), a, mul());
                else if (take("-")) a = op(new Sub(), a, mul());
                else return a;
            }
        }

        IValue mul() {
            IValue a = unary();
            while (true) {
                if (take("*")) a = op(new Mul(), a, unary());
                else if (take("/")) a = op(new Div(), a, unary());
                else return a;
            }
        }

        IValue unary() {
            if (take("-")) return op(new Inv(), unary());
            return pow();
        }

        IValue pow() {
            IValue a = primary();
            if (take("^")) return op(new Pow(), a, unary());
            return a;
        }

        IValue primary() {
            String s = peek();
            if (s.isEmpty()) throw new IllegalArgumentException("end");
            if (take("(")) {
                IValue v = or();
                if (!take(")")) throw new IllegalArgumentException(")");
                return v;
            }
            if (OPERATOR_TOKENS.contains(s) || s.equals(")") || s.equals(",")) throw new IllegalArgumentException(s);
            i++;
            var forms = FUNCTIONS.get(s);
            if (forms != null && peek().equals("(")) {
                // a stateful call takes its number before its arguments: numbered as the calls stand in the text
                int slot = -1;
                if (stateful(s)) {
                    slot = slots.size();
                    slots.add(null);
                }
                take("(");
                List<IValue> args = new ArrayList<>();
                if (!peek().equals(")")) {
                    args.add(or());
                    while (take(",")) args.add(or());
                }
                if (!take(")")) throw new IllegalArgumentException(")");
                Class<? extends IOperator> c = forms.get(args.size());
                if (c == null) throw new IllegalArgumentException(s + " takes " + forms.keySet() + " arguments");
                IOperator o;
                try {
                    o = c.getDeclaredConstructor().newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalArgumentException(e);
                }
                IValue v = op(o, args.toArray(new IValue[0]));
                if (o instanceof INBTTReady n) {
                    if (slot < 0) {
                        slot = slots.size();
                        slots.add(null);
                    }
                    slots.set(slot, n);
                }
                return v;
            }
            for (ISymbole sym : symbolList) if (sym.getName().equals(s)) return sym;
            if (s.equals("pi") || s.equals("PI")) return new Constant(Math.PI);
            try {
                return new Constant(Double.parseDouble(s));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(s);
            }
        }
    }

    int getDepthMax(LinkedList<Object> list) {
        int depth, depthMax;
        {
            depthMax = 0;
            depth = 0;
            Iterator<Object> i = list.iterator();
            while (i.hasNext()) {
                Object o = i.next();
                if (o instanceof String) {
                    String str = (String) o;
                    if (str.equals("(")) depth++;
                    if (str.equals(")")) depth--;
                    depthMax = Math.max(depthMax, depth);
                }
            }
        }
        return depthMax;
    }

    public double getValue() {
        if (root == null)
            return 0.0;
        return root.getValue();
    }

    public double getValue(double deltaT) {
        if (root == null)
            return 0.0;
        for (IProcess p : processList) {
            p.process(deltaT);
        }
        return root.getValue();
    }

    public boolean isValid() {
        return root != null;
    }

    /**
     * The stateful functions (ramp, integrate, derivate, pid, rc) skip a step whose new state would not be finite: they
     * hold their last state, as ramp did, and go on once the input is finite again. 1.12 took the NaN of one 0/0 input
     * into the state, saved it, and the program output NaN (shown as 0 V) until it was retyped. A NaN already in a save
     * loads as 0 (this).
     */
    static double finiteOr0(double v) {
        return Double.isFinite(v) ? v : 0;
    }

    public static class Eguals extends OperatorAB {
        @Override
        public double getValue() {
            return (a.getValue() > 0.5) == (b.getValue() > 0.5) ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class NotEguals extends OperatorAB {
        @Override
        public double getValue() {
            return (a.getValue() > 0.5) != (b.getValue() > 0.5) ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    /** a == b: equal within 0.01 (Baughn 2026-10-30: signals are rarely exactly equal). */
    public static class Equal extends OperatorAB {
        public static final double TOLERANCE = 0.01;

        @Override
        public double getValue() {
            return Math.abs(a.getValue() - b.getValue()) <= TOLERANCE ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class NotEqual extends OperatorAB {
        @Override
        public double getValue() {
            return Math.abs(a.getValue() - b.getValue()) > Equal.TOLERANCE ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class BiggerOrEqual extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() >= b.getValue() ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class SmallerOrEqual extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() <= b.getValue() ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Bigger extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() > b.getValue() ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Smaller extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() < b.getValue() ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class And extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() > 0.5 && b.getValue() > 0.5 ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Or extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() > 0.5 || b.getValue() > 0.5 ? 1.0 : 0.0;
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Add extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() + b.getValue();
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Sub extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() - b.getValue();
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Mul extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() * b.getValue();
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Div extends OperatorAB {
        @Override
        public double getValue() {
            return a.getValue() / b.getValue();
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }


    public static class Inv implements IOperator {
        IValue a;

        @Override
        public double getValue() {
            return -a.getValue();
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    /** !a: on (1) while a is off (0.5 or below), else 0 (Baughn 2026-10-30; 1.12 gave 1 - a). */
    public static class Not implements IOperator {
        IValue a;

        @Override
        public double getValue() {
            return a.getValue() > 0.5 ? 0.0 : 1.0;
        }

        @Override
        public void setOperator(IValue[] values) {
            a = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Bracket implements IOperator {
        IValue a;

        @Override
        public double getValue() {
            return a.getValue();
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 0;
        }
    }

    public static class Abs implements IOperator {
        IValue a;

        @Override
        public double getValue() {
            return Math.abs(a.getValue());
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 1;
        }
    }

    public static class Sin implements IOperator {
        IValue a;

        @Override
        public double getValue() {
            return Math.sin(a.getValue());
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 2;
        }
    }

    public static class Cos implements IOperator {
        IValue a;

        @Override
        public double getValue() {
            return Math.cos(a.getValue());
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 2;
        }
    }

    public static class Asin implements IOperator {
        IValue a;

        @Override
        public double getValue() {
            return Math.asin(a.getValue());
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 2;
        }
    }


    public static class Acos implements IOperator {
        IValue a;

        @Override
        public double getValue() {
            return Math.acos(a.getValue());
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 2;
        }
    }


    public static class Pow implements IOperator {
        IValue a, b;

        @Override
        public double getValue() {
            return Math.pow(a.getValue(), b.getValue());
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
            this.b = values[1];
        }

        @Override
        public int getRedstoneCost() {
            return 2;
        }
    }

    public static class Ramp implements IOperator, INBTTReady, IProcess {
        public double counter = 0.0;

        public IValue periode;

        @Override
        public double getValue() {
            return counter;
        }

        @Override
        public void readFromNBT(CompoundTag nbt, String str) {
            counter = finiteOr0(nbt.getDoubleOr(str + "counter", 0.0));
        }

        @Override
        public void writeToNBT(CompoundTag nbt, String str) {

            nbt.putDouble(str + "counter", counter);
        }

        @Override
        public void process(double time) {
            double p = periode.getValue();
            // a period of 0, below or NaN holds the ramp (1.12 ran it backwards or to NaN, for good)
            if (!(p > 0)) return;
            counter += time / p;
            if (counter >= 1.0) counter -= 1.0;
            if (counter >= 1.0) counter = 0;
        }

        @Override
        public void setOperator(IValue[] values) {
            this.periode = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 3;
        }
    }

    public static class Integrator implements IOperator, INBTTReady, IProcess {
        public double counter = 0.0;
        public IValue probe, reset;

        @Override
        public double getValue() {
            return counter;
        }

        @Override
        public void readFromNBT(CompoundTag nbt, String str) {
            counter = finiteOr0(nbt.getDoubleOr(str + "counter", 0.0));
        }

        @Override
        public void writeToNBT(CompoundTag nbt, String str) {
            nbt.putDouble(str + "counter", counter);
        }

        @Override
        public void process(double time) {
            double next = counter + time * probe.getValue();
            if (Double.isFinite(next)) counter = next;   // (a non-finite input holds the sum)
            if (reset.getValue() > 0.5) counter = 0;
        }

        @Override
        public void setOperator(IValue[] values) {
            this.probe = values[0];
            this.reset = values[1];
        }

        @Override
        public int getRedstoneCost() {
            return 4;
        }
    }

    public static class IntegratorMinMax implements IOperator, INBTTReady, IProcess {
        public double counter = 0.0;

        public IValue probe, min, max;

        @Override
        public double getValue() {
            return counter;
        }

        @Override
        public void readFromNBT(CompoundTag nbt, String str) {
            counter = finiteOr0(nbt.getDoubleOr(str + "counter", 0.0));
        }

        @Override
        public void writeToNBT(CompoundTag nbt, String str) {
            nbt.putDouble(str + "counter", counter);
        }

        @Override
        public void process(double time) {
            double next = counter + time * probe.getValue();
            if (next < min.getValue()) next = min.getValue();
            if (next > max.getValue()) next = max.getValue();
            if (Double.isFinite(next)) counter = next;   // (a non-finite input or bound holds the sum)
        }

        @Override
        public void setOperator(IValue[] values) {
            this.probe = values[0];
            this.min = values[1];
            this.max = values[2];
        }

        @Override
        public int getRedstoneCost() {
            return 4;
        }
    }

    /**
     * derivate(x): the change of x per second over the last step. Its first step has no previous value: it reads 0
     * then (1.12 took the previous value as 0, a spike of x / dt when a program started).
     */
    public static class Derivator implements IOperator, INBTTReady, IProcess {
        public double old = 0.0, value = 0.0;
        boolean primed;
        public IValue probe;

        @Override
        public double getValue() {
            return value;
        }

        @Override
        public void readFromNBT(CompoundTag nbt, String str) {
            old = finiteOr0(nbt.getDoubleOr(str + "old", 0.0));
            value = finiteOr0(nbt.getDoubleOr(str + "value", 0.0));
            primed = nbt.contains(str + "old");
        }

        @Override
        public void writeToNBT(CompoundTag nbt, String str) {
            nbt.putDouble(str + "old", old);
            nbt.putDouble(str + "value", value);
        }

        @Override
        public void process(double time) {
            double next = probe.getValue();
            double v = primed ? (next - old) / time : 0;
            if (!Double.isFinite(next) || !Double.isFinite(v)) return;   // (held: see Equation.finiteOr0)
            value = v;
            old = next;
            primed = true;
        }

        @Override
        public void setOperator(IValue[] values) {
            this.probe = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 3;
        }
    }

    public static class Pid implements IOperator, INBTTReady, IProcess {
        public double iStack = 0.0, oldError = 0, dValue = 0;

        public IValue target, hit, p, i, d;

        @Override
        public double getValue() {
            double value = oldError * p.getValue() + iStack + dValue * d.getValue();
            return value;
        }

        @Override
        public void readFromNBT(CompoundTag nbt, String str) {
            iStack = finiteOr0(nbt.getDoubleOr(str + "iStack", 0.0));
            oldError = finiteOr0(nbt.getDoubleOr(str + "oldError", 0.0));
            dValue = finiteOr0(nbt.getDoubleOr(str + "dValue", 0.0));
        }

        @Override
        public void writeToNBT(CompoundTag nbt, String str) {
            nbt.putDouble(str + "iStack", iStack);
            nbt.putDouble(str + "oldError", oldError);
            nbt.putDouble(str + "dValue", dValue);
        }

        @Override
        public void process(double time) {
            double error = target.getValue() - hit.getValue();
            double nextI = iStack + error * time * i.getValue();
            double nextD = (error - oldError) / time;

            if (nextI > hi()) nextI = hi();
            if (nextI < lo()) nextI = lo();
            // a non-finite input, gain or bound holds the controller's state (see Equation.finiteOr0)
            if (!Double.isFinite(error) || !Double.isFinite(nextI) || !Double.isFinite(nextD)) return;
            iStack = nextI;
            dValue = nextD;
            oldError = error;
        }

        /** The integral's bounds: 0..1, or the 7-argument form's lo..hi (Baughn 2026-10-30; 1.12 held it in 0..1 always). */
        double lo() {
            return 0;
        }

        double hi() {
            return 1;
        }

        @Override
        public void setOperator(IValue[] values) {
            this.target = values[0];
            this.hit = values[1];
            this.p = values[2];
            this.i = values[3];
            this.d = values[4];
        }

        @Override
        public int getRedstoneCost() {
            return 12;
        }
    }

    public static class PidMinMax extends Pid {
        public IValue min, max;

        @Override
        double lo() {
            return Math.min(min.getValue(), max.getValue());
        }

        @Override
        double hi() {
            return Math.max(min.getValue(), max.getValue());
        }

        @Override
        public double getValue() {
            return Math.max(min.getValue(), Math.min(max.getValue(), super.getValue()));
        }

        @Override
        public void setOperator(IValue[] values) {
            super.setOperator(values);
            min = values[5];
            max = values[6];
        }

        @Override
        public int getRedstoneCost() {
            return super.getRedstoneCost() + 2;
        }
    }

    public static class Min implements IOperator {
        public IValue a, b;

        @Override
        public double getValue() {
            return Math.min(a.getValue(), b.getValue());
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
            this.b = values[1];
        }

        @Override
        public int getRedstoneCost() {
            return 2;
        }
    }

    public static class Max implements IOperator {
        public IValue a, b;

        @Override
        public double getValue() {
            return Math.max(a.getValue(), b.getValue());
        }

        @Override
        public void setOperator(IValue[] values) {
            this.a = values[0];
            this.b = values[1];
        }

        @Override
        public int getRedstoneCost() {
            return 2;
        }
    }

    /**
     * Set/reset latch, rs(set, reset): set on (above 0.5) sets it, reset on clears it (reset wins; 1.12 switched at 0.6). 26.x: it steps in
     * process, once a tick, and getValue only reads it (it stepped whenever it was read: never inside an if's branch
     * not taken, twice if read twice). 1.12 took rs(reset, set); older programs are rewritten on load
     * (ProgramUpgrade, Baughn 2026-10-30).
     */
    public static class Rs implements IOperator, INBTTReady, IProcess {
        public boolean state = false;

        public IValue set, reset;

        @Override
        public void process(double time) {
            if (set.getValue() > 0.5) state = true;
            if (reset.getValue() > 0.5) state = false;
        }

        @Override
        public double getValue() {
            return state ? 1.0 : 0.0;
        }

        @Override
        public void readFromNBT(CompoundTag nbt, String str) {
            state = nbt.getBooleanOr(str + "state", false);
        }

        @Override
        public void writeToNBT(CompoundTag nbt, String str) {
            nbt.putBoolean(str + "state", state);
        }

        @Override
        public void setOperator(IValue[] values) {
            this.set = values[0];
            this.reset = values[1];
        }

        @Override
        public int getRedstoneCost() {
            return 3;
        }
    }

    /** First-order lag, rc(x, tau): follows x with time constant tau seconds. 1.12 took rc(tau, x) (ProgramUpgrade). */
    public static class RC implements IOperator, INBTTReady, IProcess {
        public double state;

        public IValue tao, input;

        @Override
        public double getValue() {
            return state;
        }

        @Override
        public void process(double time) {
            double tao = Math.max(time, this.tao.getValue());
            double next = state + (input.getValue() - state) / tao * time;
            if (Double.isFinite(next)) state = next;   // (a non-finite input or tau holds it: see Equation.finiteOr0)
        }

        @Override
        public void readFromNBT(CompoundTag nbt, String str) {
            state = finiteOr0(nbt.getDoubleOr(str + "state", 0.0));
        }

        @Override
        public void writeToNBT(CompoundTag nbt, String str) {
            nbt.putDouble(str + "state", state);
        }

        @Override
        public void setOperator(IValue[] values) {
            this.input = values[0];
            this.tao = values[1];
        }

        @Override
        public int getRedstoneCost() {
            return 3;
        }

    }

    public static class If implements IOperator {
        public IValue condition, thenValue, elseValue;

        @Override
        public double getValue() {
            return condition.getValue() > 0.5 ? thenValue.getValue() : elseValue.getValue();
        }

        @Override
        public void setOperator(IValue[] values) {
            this.condition = values[0];
            this.thenValue = values[1];
            this.elseValue = values[2];
        }

        @Override
        public int getRedstoneCost() {
            return 2;
        }

    }

    public static class BatteryCharge implements IOperator {
        public BatteryCharge() {
            FunctionTable uFq = Eln.batteryVoltageFunctionTable;
            double dq = 0.001;
            double q = 0;
            eMax = 0;
            while (q <= 1.0) {
                eMax += uFq.getValue(q) * dq;
                q += dq;
            }
        }

        double eMax;
        public IValue probe;

        @Override
        public void setOperator(IValue[] values) {
            this.probe = values[0];
        }

        @Override
        public int getRedstoneCost() {
            return 8;
        }

        @Override
        public double getValue() {
            FunctionTable uFq = Eln.batteryVoltageFunctionTable;
            double probeU = probe.getValue();
            // (at or over a full cell's voltage it reads full: the lead-acid curve is flat past full, and the walk below
            // would never end)
            if (probeU >= uFq.getValue(1.0)) return 1;
            double q = 0, dq = 0.001;
            double e = 0;
            double u;

            while ((u = uFq.getValue(q)) < probeU) {
                e += u * dq;
                q += dq;
            }

            // at most a full charge (1.12 went past 1 between the full voltage and 1.5)
            return Math.min(1, e / eMax);
        }
    }

    /**
     * Rescale input values.
     * <p>
     * scale(X, in0, in1, out0, out1) = (X - in0) / (in1 - in0) * (out1 - out0) + out0
     */
    public static class Scale implements IOperator {
        private IValue x, in0, in1, out0, out1;

        @Override
        public void setOperator(IValue[] values) {
            x = values[0];
            in0 = values[1];
            in1 = values[2];
            out0 = values[3];
            out1 = values[4];
        }

        @Override
        public int getRedstoneCost() {
            return 5;
        }

        @Override
        public double getValue() {
            double xv = x.getValue(),
                in0v = in0.getValue(), in1v = in1.getValue(),
                out0v = out0.getValue(), out1v = out1.getValue();

            return (xv - in0v) / (in1v - in0v) * (out1v - out0v) + out0v;
        }
    }

    public boolean isSymboleUsed(ISymbole iSymbole) {
        if (!isValid()) return false;
        return stringList.contains(iSymbole.getName());
    }

    @Override
    public void readFromNBT(CompoundTag nbt, String str) {
        if (!isValid()) return;
        int idx = 0;
        for (INBTTReady o : nbtList) {
            o.readFromNBT(nbt, str + idx);
            idx++;
        }
    }

    @Override
    public void writeToNBT(CompoundTag nbt, String str) {
        if (!isValid()) return;
        int idx = 0;
        for (INBTTReady o : nbtList) {
            o.writeToNBT(nbt, str + idx);
            idx++;
        }
    }

    public int getOperatorCount() {
        return operatorCount;
    }
}
