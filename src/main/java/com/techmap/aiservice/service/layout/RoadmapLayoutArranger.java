package com.techmap.aiservice.service.layout;

import com.techmap.aiservice.dto.response.EdgeStyle;
import com.techmap.aiservice.dto.response.Measured;
import com.techmap.aiservice.dto.response.N8nEdgeResponse;
import com.techmap.aiservice.dto.response.N8nGenRoadmapResponse;
import com.techmap.aiservice.dto.response.N8nNodeResponse;
import com.techmap.aiservice.dto.response.NodeStyle;
import com.techmap.aiservice.dto.response.Position;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;

/**
 * Re-lays out an AI generated roadmap so that it reads left to right in learning order. Coordinates proposed by the
 * model are replaced: each node goes to the column given by its longest prerequisite chain, edges that only repeat a
 * longer chain are removed, and rows are chosen so that each column reads from top to bottom in study order while
 * curved edges avoid running behind other nodes.
 * Topics can then be numbered in a suggested study order. A roadmap that cannot be ordered (cycle, ambiguous ids, no
 * usable edge) is left as is.
 */
@Slf4j
public final class RoadmapLayoutArranger {

    static final double COLUMN_GAP = 120;
    static final double ROW_GAP = 60;
    static final double DEFAULT_WIDTH = 220;
    static final double DEFAULT_HEIGHT = 100;

    /** How many partial row assignments are carried from one node to the next. */
    private static final int BEAM_WIDTH = 200;
    private static final int SPARE_ROWS = 2;
    private static final double HIDDEN_EDGE_COST = 1000;
    private static final double LOWER_ROW_COST = 0.001;
    private static final double EDGE_CLEARANCE = 12;
    private static final int CURVE_SAMPLES = 60;

    private static final String SOURCE_HANDLE = "right-out";
    private static final String TARGET_HANDLE = "left-in";
    private static final String STEP_PREFIX = "^\\s*\\d{1,2}[.)]\\s+";

    private RoadmapLayoutArranger() {
    }

    /** The prerequisite graph of a roadmap that can be ordered, with its node ids in suggested study order. */
    private record Graph(Map<String, N8nNodeResponse> nodes, Map<String, Set<String>> successors,
                         List<N8nEdgeResponse> edges, List<String> order) {
    }

    public static void arrange(N8nGenRoadmapResponse roadmap) {
        Graph graph = readGraph(roadmap);
        if (graph == null) {
            return;
        }
        Map<String, N8nNodeResponse> nodes = graph.nodes();

        List<N8nEdgeResponse> directEdges = graph.edges().stream()
                .filter(edge -> !hasLongerPath(edge.getSource(), edge.getTarget(), graph.successors()))
                .toList();

        Set<String> connected = new HashSet<>();
        directEdges.forEach(edge -> {
            connected.add(edge.getSource());
            connected.add(edge.getTarget());
        });

        // Headings that no edge touches are not learning steps, so they stay out of the columns.
        List<N8nNodeResponse> headings = nodes.values().stream()
                .filter(node -> !"TOPIC_NODE".equals(node.getNodeType()) && !connected.contains(node.getNodeId()))
                .toList();
        Set<String> headingIds = new HashSet<>();
        headings.forEach(node -> headingIds.add(node.getNodeId()));

        positionColumns(nodes, directEdges, graph.order(), headingIds);
        positionHeadings(headings);
        directEdges.forEach(RoadmapLayoutArranger::attachHandles);

        log.info("roadmap layout arranged: nodes={}, edges={} (removed {})",
                nodes.size(), directEdges.size(), roadmap.getEdges().size() - directEdges.size());
        roadmap.setEdges(new ArrayList<>(directEdges));
    }

    /**
     * Prefixes each topic label with its place in the suggested study order. A topic always comes after all of its
     * prerequisites; among topics that are ready, the one the model listed first goes first.
     */
    public static void numberSteps(N8nGenRoadmapResponse roadmap) {
        Graph graph = readGraph(roadmap);
        if (graph == null) {
            return;
        }
        int step = 0;
        for (String id : graph.order()) {
            N8nNodeResponse node = graph.nodes().get(id);
            if ("TOPIC_NODE".equals(node.getNodeType()) && node.getLabel() != null) {
                node.setLabel(++step + ". " + node.getLabel().replaceFirst(STEP_PREFIX, ""));
            }
        }
    }

    private static Graph readGraph(N8nGenRoadmapResponse roadmap) {
        if (roadmap == null || roadmap.getNodes() == null || roadmap.getEdges() == null) {
            return null;
        }

        Map<String, N8nNodeResponse> nodes = new LinkedHashMap<>();
        for (N8nNodeResponse node : roadmap.getNodes()) {
            if (node == null || node.getNodeId() == null || nodes.put(node.getNodeId(), node) != null) {
                log.warn("roadmap layout kept as generated: node ids are missing or duplicated");
                return null;
            }
        }

        Map<String, Set<String>> successors = new HashMap<>();
        nodes.keySet().forEach(id -> successors.put(id, new LinkedHashSet<>()));
        List<N8nEdgeResponse> usableEdges = new ArrayList<>();
        for (N8nEdgeResponse edge : roadmap.getEdges()) {
            if (edge == null
                    || !nodes.containsKey(edge.getSource())
                    || !nodes.containsKey(edge.getTarget())
                    || edge.getSource().equals(edge.getTarget())) {
                continue;
            }
            if (successors.get(edge.getSource()).add(edge.getTarget())) {
                usableEdges.add(edge);
            }
        }
        if (usableEdges.isEmpty()) {
            log.warn("roadmap layout kept as generated: no usable edge");
            return null;
        }

        List<String> order = topologicalOrder(new ArrayList<>(nodes.keySet()), successors);
        if (order.size() < nodes.size()) {
            log.warn("roadmap layout kept as generated: prerequisite edges contain a cycle");
            return null;
        }
        return new Graph(nodes, successors, usableEdges, order);
    }

    /**
     * Kahn's algorithm, taking ready nodes in their listed order; the result is shorter than the node list when there
     * is a cycle.
     */
    private static List<String> topologicalOrder(List<String> ids, Map<String, Set<String>> successors) {
        Map<String, Integer> pending = new HashMap<>();
        ids.forEach(id -> pending.put(id, 0));
        successors.values().forEach(targets -> targets.forEach(target -> pending.merge(target, 1, Integer::sum)));

        Map<String, Integer> listed = new HashMap<>();
        ids.forEach(id -> listed.put(id, listed.size()));
        Queue<String> ready = new PriorityQueue<>(Comparator.comparing(listed::get));
        ids.stream().filter(id -> pending.get(id) == 0).forEach(ready::add);

        List<String> order = new ArrayList<>(ids.size());
        while (!ready.isEmpty()) {
            String id = ready.poll();
            order.add(id);
            for (String target : successors.get(id)) {
                if (pending.merge(target, -1, Integer::sum) == 0) {
                    ready.add(target);
                }
            }
        }
        return order;
    }

    private static boolean hasLongerPath(String source, String target, Map<String, Set<String>> successors) {
        Deque<String> stack = new ArrayDeque<>();
        successors.get(source).stream().filter(next -> !next.equals(target)).forEach(stack::push);
        Set<String> visited = new HashSet<>();
        while (!stack.isEmpty()) {
            String id = stack.pop();
            if (id.equals(target)) {
                return true;
            }
            if (visited.add(id)) {
                successors.get(id).forEach(stack::push);
            }
        }
        return false;
    }

    /** A node's rectangle on the canvas. */
    record Box(double x, double y, double width, double height) {
        double middle() {
            return y + height / 2;
        }
    }

    /** A partial row assignment, with the penalty it has collected so far. */
    private record Candidate(Map<String, Integer> rows, Map<String, Box> boxes, double cost) {
    }

    private static void positionColumns(Map<String, N8nNodeResponse> nodes, List<N8nEdgeResponse> edges,
                                        List<String> order, Set<String> excluded) {
        Map<String, List<String>> successors = new HashMap<>();
        Map<String, List<String>> predecessors = new HashMap<>();
        edges.forEach(edge -> {
            successors.computeIfAbsent(edge.getSource(), id -> new ArrayList<>()).add(edge.getTarget());
            predecessors.computeIfAbsent(edge.getTarget(), id -> new ArrayList<>()).add(edge.getSource());
        });

        Map<String, Integer> columnOf = new HashMap<>();
        for (String id : order) {
            int column = columnOf.computeIfAbsent(id, key -> 0);
            successors.getOrDefault(id, List.of())
                    .forEach(target -> columnOf.merge(target, column + 1, Math::max));
        }

        // Each column is filled in study order, which is also its order from top to bottom.
        List<List<String>> columns = new ArrayList<>();
        for (String id : order) {
            if (excluded.contains(id)) {
                continue;
            }
            while (columns.size() <= columnOf.get(id)) {
                columns.add(new ArrayList<>());
            }
            columns.get(columnOf.get(id)).add(id);
        }

        double rowHeight = columns.stream().flatMap(List::stream)
                .mapToDouble(id -> sizeOf(nodes.get(id)).getHeight())
                .max()
                .orElse(DEFAULT_HEIGHT);
        int rowCount = columns.stream().mapToInt(List::size).max().orElse(0) + SPARE_ROWS;

        // Beam search over rows, one node at a time from left to right: an edge is judged when its target is placed,
        // by which time every node it could run behind has a position.
        List<Candidate> beam = List.of(new Candidate(Map.of(), Map.of(), 0));
        double x = 0;
        for (List<String> column : columns) {
            for (int index = 0; index < column.size(); index++) {
                String id = column.get(index);
                Measured size = sizeOf(nodes.get(id));
                List<String> sources = predecessors.getOrDefault(id, List.of());
                // Leave a row free below for every later node of this column.
                int lastRow = rowCount - (column.size() - index);
                List<Candidate> next = new ArrayList<>();
                for (Candidate candidate : beam) {
                    int firstRow = index == 0 ? 0 : candidate.rows().get(column.get(index - 1)) + 1;
                    for (int row = firstRow; row <= lastRow; row++) {
                        Box box = new Box(x, row * (rowHeight + ROW_GAP) + (rowHeight - size.getHeight()) / 2,
                                size.getWidth(), size.getHeight());
                        // Among equally good layouts, stay high.
                        double cost = candidate.cost() + LOWER_ROW_COST * row;
                        for (String source : sources) {
                            cost += Math.abs(candidate.rows().get(source) - row)
                                    + HIDDEN_EDGE_COST * hiddenBehind(source, box, candidate.boxes());
                        }
                        Map<String, Integer> rows = new HashMap<>(candidate.rows());
                        rows.put(id, row);
                        Map<String, Box> boxes = new HashMap<>(candidate.boxes());
                        boxes.put(id, box);
                        next.add(new Candidate(rows, boxes, cost));
                    }
                }
                next.sort(Comparator.comparingDouble(Candidate::cost));
                beam = next.subList(0, Math.min(BEAM_WIDTH, next.size()));
            }
            x += column.stream().mapToDouble(id -> sizeOf(nodes.get(id)).getWidth()).max().orElse(0) + COLUMN_GAP;
        }

        Map<String, Box> boxes = beam.get(0).boxes();
        double top = boxes.values().stream().mapToDouble(Box::y).min().orElse(0);
        boxes.forEach((id, box) -> place(nodes.get(id), box.x(), box.y() - top));
    }

    /** How many placed nodes the edge from {@code source} to {@code target} runs behind. */
    private static long hiddenBehind(String source, Box target, Map<String, Box> placed) {
        return placed.entrySet().stream()
                .filter(other -> !other.getKey().equals(source))
                .filter(other -> runsBehind(placed.get(source), target, other.getValue()))
                .count();
    }

    /**
     * Whether the editor's bezier edge from the right side of {@code source} to the left side of {@code target} passes
     * behind {@code other}. Both control points sit halfway across, level with their own end.
     */
    static boolean runsBehind(Box source, Box target, Box other) {
        double startX = source.x() + source.width();
        double middleX = (startX + target.x()) / 2;
        for (int sample = 0; sample <= CURVE_SAMPLES; sample++) {
            double t = (double) sample / CURVE_SAMPLES;
            double u = 1 - t;
            double px = u * u * u * startX + 3 * u * t * middleX + t * t * t * target.x();
            double py = (u * u * u + 3 * u * u * t) * source.middle() + (3 * u * t * t + t * t * t) * target.middle();
            if (px > other.x() - EDGE_CLEARANCE && px < other.x() + other.width() + EDGE_CLEARANCE
                    && py > other.y() - EDGE_CLEARANCE && py < other.y() + other.height() + EDGE_CLEARANCE) {
                return true;
            }
        }
        return false;
    }

    private static void positionHeadings(List<N8nNodeResponse> headings) {
        double x = 0;
        for (N8nNodeResponse heading : headings) {
            Measured size = sizeOf(heading);
            place(heading, x, -(size.getHeight() + ROW_GAP));
            x += size.getWidth() + COLUMN_GAP;
        }
    }

    /** Returns the node's size, filling in defaults for anything the model omitted. */
    private static Measured sizeOf(N8nNodeResponse node) {
        if (node.getStyle() == null) {
            NodeStyle style = new NodeStyle();
            style.setType("TOPIC_NODE".equals(node.getNodeType()) ? "rectangle topic" : "label");
            node.setStyle(style);
        }
        Measured measured = node.getStyle().getMeasured();
        if (measured == null) {
            measured = new Measured();
            node.getStyle().setMeasured(measured);
        }
        if (measured.getWidth() == null || measured.getWidth() <= 0) {
            measured.setWidth(DEFAULT_WIDTH);
        }
        if (measured.getHeight() == null || measured.getHeight() <= 0) {
            measured.setHeight(DEFAULT_HEIGHT);
        }
        return measured;
    }

    private static void place(N8nNodeResponse node, double x, double y) {
        sizeOf(node);
        Position position = new Position();
        position.setX(x);
        position.setY(y);
        node.getStyle().setPosition(position);
    }

    private static void attachHandles(N8nEdgeResponse edge) {
        EdgeStyle style = edge.getStyle() != null ? edge.getStyle() : new EdgeStyle();
        style.setSourceHandle(SOURCE_HANDLE);
        style.setTargetHandle(TARGET_HANDLE);
        // Curves keep edges apart where right-angled ones would share a trunk and look like other connections.
        style.setType("default");
        // The editor lets this override its default even when null, so it must carry a value.
        if (style.getAnimated() == null) {
            style.setAnimated(false);
        }
        edge.setStyle(style);
    }
}
