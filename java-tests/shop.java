import shop.*;
import shop.default_.DefaultModule;
import shop.util.*;
import shop.util.deep.down.Down;
import java.util.*;
import java.util.function.Function;

public class Main {
    static String area(Shape s) {
        if (s instanceof Shape.Circle c) return "円 " + c.r();
        if (s instanceof Shape.Rect r) return "四角 " + r.w() + "x" + r.h();
        return "なし";
    }

    public static void main(String[] args) throws Exception {
        // レコード
        Item tea = new Item("tea", 100, List.of("hot", "green"));
        System.out.println(tea.name() + " " + tea.cost() + " " + tea.tags() + " " + tea.discount(10));
        Item more = tea.tagged("new");
        for (String t : more.tags()) System.out.print(t.toUpperCase() + " ");
        System.out.println(Item.of("x").tags().isEmpty() + " " + Item.default_());

        // trait と、継承した型
        Priced p = tea;
        Sale sale = new Sale("sale", 5);
        Item asItem = sale;
        System.out.println(p.price() + " " + p.label() + " " + p.rate() + " " + asItem.price() + " " + asItem.label() + " " + sale.off() + " " + sale.tags());
        Item cheaper = sale.cheaper(tea);
        System.out.println(cheaper.name());

        // equals と hashCode
        Map<Item, Integer> stock = new HashMap<>();
        stock.put(tea, 3);
        System.out.println(stock.get(new Item("tea", 999, List.of())) + " " + tea.eq(sale));

        // enum
        for (Shape s : List.of(new Shape.Circle(2), new Shape.Rect(2, 3), Shape.Empty())) System.out.println(area(s) + " " + Shop.area(s));
        // enum の共通のメンバー
        Shape rect = new Shape.Rect(2, 3);
        System.out.println(rect.title() + " " + rect.corners() + " " + rect.grow(2) + " " + Shape.unitCircle());
        Priced priced = Shape.Empty();
        System.out.println(priced.price() + " " + priced.label() + " " + rect.cheaper(Shape.Empty()) + " " + rect.rate());
        rect.run();
        new Shape.Circle(1).run();
        Opt<String> some = new Opt.Some<>("v");
        Opt<Integer> none = Opt.None();
        System.out.println(((Opt.Some<String>) some).value().length() + " " + (none instanceof Opt.Some<Integer>));

        // Java の interface とクラス
        Runnable task = new Task(7);
        Thread th = new Thread(task);
        th.start();
        th.join();
        Bag bag = Bag.create("bag");
        ArrayList<?> list = bag;
        System.out.println(bag.hello() + " " + list.size());

        // ジェネリクス
        Pair<String, Integer> pair = new Pair<>("a", 1);
        int second = pair.second();
        Pair<List<String>, Item> nested = new Pair<>(List.of("q"), tea);
        System.out.println(second + " " + nested.first().get(0) + " " + nested.second().name());
        Source<Integer> src = new Const(42);
        int got = src.get();
        String same = Shop.id("same");
        System.out.println(got + " " + same + " " + Shop.<List<Integer>>id(List.of(1, 2)).get(1));

        // 関数、Optional、List
        List<Item> items = List.of(tea, sale);
        System.out.println(Shop.add(1, 2) + " " + Shop.total() + " " + Shop.names(items));
        Optional<Item> found = Shop.find("sale", items);
        System.out.println(found.map(Item::name).orElse("?") + " " + Shop.find("zzz", items).isPresent());
        System.out.println(Shop.orZero(Optional.of(5)) + " " + Shop.orZero(Optional.empty()));
        System.out.println(Shop.twice(x -> x * 10, 3) + " " + Shop.adder(1, 2) + " " + Shop.long_(1L << 40));
        System.out.println(Shop.hello() + " " + Shop.kind(1) + " " + Shop.kind("s"));
        Shop.show("shown");
        Shop.tick();
        Shop.tick();
        System.out.println("count " + Shop.count());
        System.out.println(Util.half(3) + " " + Util.origin().x() + " " + new Point(3, 4).y());
        Point corner = new Corner(6);
        Mark mark = new Mark.At(corner);
        System.out.println(((Corner) corner).sum() + " " + ((Mark.At) mark).p().x() + " " + (Mark.Off() instanceof Mark.At) + " " + Util.double_(21) + " " + Down.far(corner));
        System.out.println(new shop.default_.Default(5).v() + " " + DefaultModule.one().v() + " " + new shop.lower_.Inner(1).up().n() + " " + corner.getClass().getName());

        // エラー
        try { new Item(null, 1, List.of()); } catch (NullPointerException e) { System.out.println(e.getMessage()); }
        try { Shop.fail(1); } catch (RuntimeException e) { System.out.println("例外 " + e.getMessage()); }
        try { tea.tags().add("no"); } catch (UnsupportedOperationException e) { System.out.println("変更できない"); }
        // Result<T> を返す関数は T を返す。失敗なら、もとの例外
        try {
            System.out.println(Shop.parsePrice("120") + 1);
            Shop.checkStock(1);
            Shop.parsePrice("abc");
        } catch (NumberFormatException e) { System.out.println("読めない " + e.getMessage());
        } catch (Exception e) { System.out.println("ここには来ない " + e); }
        // Dict と Set
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("tea", 3);
        System.out.println(Shop.addAll(counts) + " " + Shop.lengths(List.of("a", "bb", "c")).get(1).get(1) + " " + Shop.uniq(List.of(3, 1, 3)).contains(1));
        Stock st = new Stock(counts, Set.of("new"));
        System.out.println(st.counts().get("tea") + " " + st.tags() + " " + st);
        try { st.counts().put("x", 1); } catch (UnsupportedOperationException e) { System.out.println("変更できない"); }
        // @Ord は Comparable<Rank>
        List<Rank> ranks = new ArrayList<>(List.of(new Rank(3), new Rank(1), new Rank(2)));
        Collections.sort(ranks);
        System.out.println(ranks + " " + Collections.max(ranks) + " " + (new Rank(1).compareTo(new Rank(2)) < 0));
        try { Shop.checkStock(-1); } catch (Exception e) { System.out.println(e.getMessage()); }
    }
}
