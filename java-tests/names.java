import names.*;
import java.util.*;

public class Main {
    public static void main(String[] args) throws Exception {
        // Java の予約語や、Object のメソッドと重なる名前には _ が付く
        Names n = new Names(1, "g", 2);
        System.out.println(n.size() + " " + n.get() + " " + n.class_() + " " + n.toString_() + " " + n.inner().v());
        System.out.println(new Names.Inner(5).up());

        // 演算子の trait と、フィールドのない型
        Vec v = new Vec(1, 2).add(new Vec(0.5, 0.5)).neg();
        System.out.println(v.x() + " " + v.y() + " " + v.add(new Zero()).x());

        // 型引数のある enum
        Tree<String> t = new Tree.Node<>(new Tree.Node<>(Tree.Leaf(), "a", Tree.Leaf()), "b", Tree.Leaf());
        System.out.println(NamesModule.depth(t) + " " + ((Tree.Node<String>) t).value().toUpperCase());

        // 同梱のライブラリ
        Matrix m = Matrix.ofRows(List.of(List.of(2.0, 1.0), List.of(1.0, 3.0)));
        Optional<Matrix> inv = m.inverse();
        System.out.println(m.det() + " " + inv.map(x -> x.mul(m).near(1e-9, NamesModule.identity(2))).orElse(false) + " " + m.lu().getClass().getName());
        System.out.println(m.map(x -> (double) x * 2).toRows());
        System.out.println(m.equals(Matrix.ofValues(2, 2, List.of(2.0, 1.0, 1.0, 3.0))));

        // Seq、Maybe、関数
        System.out.println(NamesModule.maybes() + " " + NamesModule.fns().size() + " " + NamesModule.names() + " " + NamesModule.合計(List.of(1, 2, 3)));
        Comparable<Integer> c = new compare(5);
        System.out.println(c.compareTo(3));

        // いくつものスレッドから同時に使う
        List<Thread> threads = new ArrayList<>();
        int[] ok = new int[8];
        for (int i = 0; i < 8; i++) {
            int k = i;
            threads.add(new Thread(() -> { for (int j = 0; j < 200; j++) if (NamesModule.合計(List.of(k, j)) == k + j) ok[k]++; }));
        }
        for (Thread th : threads) th.start();
        for (Thread th : threads) th.join();
        System.out.println(Arrays.stream(ok).sum());
    }
}
