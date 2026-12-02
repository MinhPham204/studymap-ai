package com.techmap.aiservice.service.layout;

import com.techmap.aiservice.dto.response.EdgeStyle;
import com.techmap.aiservice.dto.response.Measured;
import com.techmap.aiservice.dto.response.N8nEdgeResponse;
import com.techmap.aiservice.dto.response.N8nGenRoadmapResponse;
import com.techmap.aiservice.dto.response.N8nNodeResponse;
import com.techmap.aiservice.dto.response.NodeStyle;
import com.techmap.aiservice.dto.response.Position;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoadmapLayoutArrangerTest {

    @Test
    void placesNodesLeftToRightAndDropsShortcutEdges() {
        N8nGenRoadmapResponse roadmap = roadmap(
                List.of(topic("base"), topic("supply"), topic("elasticity"), topic("consumer"),
                        topic("cost"), topic("competition"), topic("monopoly"), topic("review")),
                edge("base", "supply"), edge("base", "elasticity"), edge("supply", "elasticity"),
                edge("supply", "consumer"), edge("elasticity", "consumer"), edge("base", "cost"),
                edge("consumer", "competition"), edge("cost", "competition"), edge("cost", "monopoly"),
                edge("elasticity", "monopoly"), edge("consumer", "review"));

        RoadmapLayoutArranger.arrange(roadmap);

        List<String> kept = roadmap.getEdges().stream().map(e -> e.getSource() + ">" + e.getTarget()).toList();
        assertEquals(List.of("base>supply", "supply>elasticity", "elasticity>consumer", "base>cost",
                "consumer>competition", "cost>competition", "cost>monopoly", "elasticity>monopoly",
                "consumer>review"), kept);

        for (N8nEdgeResponse edge : roadmap.getEdges()) {
            assertTrue(position(roadmap, edge.getSource()).getX() < position(roadmap, edge.getTarget()).getX(),
                    edge.getSource() + " must be left of " + edge.getTarget());
            assertEquals("right-out", edge.getStyle().getSourceHandle());
            assertEquals("left-in", edge.getStyle().getTargetHandle());
            assertEquals("default", edge.getStyle().getType());
            assertEquals(false, edge.getStyle().getAnimated());
        }
        assertEquals(0, position(roadmap, "base").getX());
        assertNoOverlap(roadmap.getNodes());
    }

    @Test
    void curvesExistingEdgeStylesAndFillsMissingNodeStyle() {
        N8nNodeResponse bare = topic("b");
        bare.setStyle(null);
        N8nEdgeResponse decorated = edge("a", "b");
        EdgeStyle style = new EdgeStyle();
        style.setType("straight");
        style.setSourceHandle("top-out");
        style.setDecoration(java.util.Map.of("stroke", "#ff0000"));
        decorated.setStyle(style);
        N8nGenRoadmapResponse roadmap = roadmap(List.of(topic("a"), bare), decorated);

        RoadmapLayoutArranger.arrange(roadmap);

        assertEquals("default", roadmap.getEdges().get(0).getStyle().getType());
        assertEquals("#ff0000", roadmap.getEdges().get(0).getStyle().getDecoration().get("stroke"));
        assertEquals("right-out", roadmap.getEdges().get(0).getStyle().getSourceHandle());
        assertEquals("rectangle topic", bare.getStyle().getType());
        assertEquals(RoadmapLayoutArranger.DEFAULT_WIDTH, bare.getStyle().getMeasured().getWidth());
        assertNoOverlap(roadmap.getNodes());
    }

    @Test
    void dropsDuplicateSelfAndDanglingEdges() {
        N8nGenRoadmapResponse roadmap = roadmap(List.of(topic("a"), topic("b")),
                edge("a", "b"), edge("a", "b"), edge("a", "a"), edge("a", "missing"), edge(null, "b"));

        RoadmapLayoutArranger.arrange(roadmap);

        assertEquals(1, roadmap.getEdges().size());
    }

    @Test
    void placesUnconnectedHeadingsAboveTheColumns() {
        N8nNodeResponse heading = topic("title");
        heading.setNodeType("NO_TOPIC_NODE");
        N8nGenRoadmapResponse roadmap = roadmap(List.of(heading, topic("a"), topic("b")), edge("a", "b"));

        RoadmapLayoutArranger.arrange(roadmap);

        assertTrue(heading.getStyle().getPosition().getY() < 0);
        assertNoOverlap(roadmap.getNodes());
    }

    @Test
    void leavesCyclicRoadmapUnchanged() {
        N8nGenRoadmapResponse roadmap = roadmap(List.of(topic("a"), topic("b"), topic("c")),
                edge("a", "b"), edge("b", "c"), edge("c", "a"));

        RoadmapLayoutArranger.arrange(roadmap);

        assertEquals(3, roadmap.getEdges().size());
        assertNull(roadmap.getEdges().get(0).getStyle());
        assertNull(roadmap.getNodes().get(0).getStyle().getPosition());
    }

    @Test
    void leavesRoadmapUnchangedWhenIdsAreAmbiguousOrThereIsNoEdge() {
        N8nGenRoadmapResponse duplicated = roadmap(List.of(topic("a"), topic("a")), edge("a", "a"));
        N8nGenRoadmapResponse unconnected = roadmap(List.of(topic("a"), topic("b")));

        RoadmapLayoutArranger.arrange(duplicated);
        RoadmapLayoutArranger.arrange(unconnected);

        assertEquals(1, duplicated.getEdges().size());
        assertNull(unconnected.getNodes().get(0).getStyle().getPosition());
    }

    @Test
    void keepsLongEdgesClearOfTheNodesInBetween() {
        // The generated roadmap in which "cost > monopoly" ran straight behind "competition".
        N8nGenRoadmapResponse roadmap = roadmap(
                List.of(topic("base"), topic("supply"), topic("elasticity"), topic("consumer"),
                        topic("cost"), topic("competition"), topic("monopoly"), topic("review")),
                edge("base", "supply"), edge("supply", "elasticity"), edge("elasticity", "consumer"),
                edge("base", "cost"), edge("supply", "competition"), edge("cost", "competition"),
                edge("elasticity", "monopoly"), edge("cost", "monopoly"), edge("consumer", "review"),
                edge("competition", "review"), edge("monopoly", "review"));

        RoadmapLayoutArranger.arrange(roadmap);

        assertEquals(11, roadmap.getEdges().size());
        assertNoOverlap(roadmap.getNodes());
        assertNoEdgeRunsBehindANode(roadmap);
        // Three rows are enough, so nothing may drift far below the rest.
        assertTrue(roadmap.getNodes().stream().allMatch(n -> n.getStyle().getPosition().getY() <= 2 * 170));
        assertColumnsReadTopToBottom(roadmap);
    }

    @Test
    void putsLowerStepNumbersHigherInEachColumn() {
        // The generated roadmap that showed step 4 above step 3.
        N8nGenRoadmapResponse roadmap = roadmap(
                List.of(labelled("base", "Base"), labelled("supply", "Supply"), labelled("elasticity", "Elasticity"),
                        labelled("consumer", "Consumer"), labelled("cost", "Cost"),
                        labelled("competition", "Competition"), labelled("monopoly", "Monopoly"),
                        labelled("review", "Review")),
                edge("base", "supply"), edge("supply", "elasticity"), edge("supply", "consumer"),
                edge("base", "cost"), edge("cost", "competition"), edge("supply", "competition"),
                edge("elasticity", "monopoly"), edge("competition", "monopoly"), edge("consumer", "review"),
                edge("monopoly", "review"));

        RoadmapLayoutArranger.arrange(roadmap);

        assertNoOverlap(roadmap.getNodes());
        assertNoEdgeRunsBehindANode(roadmap);
        assertColumnsReadTopToBottom(roadmap);
    }

    @Test
    void ordersColumnsByStudyOrderEvenWhenListedOtherwise() {
        // "late" is listed first in its column but must be studied after "early", whose prerequisite is listed earlier.
        N8nGenRoadmapResponse roadmap = roadmap(
                List.of(labelled("root", "Root"), labelled("late", "Late"), labelled("first", "First"),
                        labelled("second", "Second"), labelled("early", "Early")),
                edge("root", "first"), edge("root", "second"), edge("second", "late"), edge("first", "early"));

        RoadmapLayoutArranger.arrange(roadmap);

        assertColumnsReadTopToBottom(roadmap);
    }

    private static void assertColumnsReadTopToBottom(N8nGenRoadmapResponse roadmap) {
        RoadmapLayoutArranger.numberSteps(roadmap);
        for (N8nNodeResponse upper : roadmap.getNodes()) {
            for (N8nNodeResponse lower : roadmap.getNodes()) {
                Position a = upper.getStyle().getPosition();
                Position b = lower.getStyle().getPosition();
                if (upper.getLabel() != null && a.getX().equals(b.getX()) && a.getY() < b.getY()) {
                    assertTrue(step(upper) < step(lower),
                            upper.getLabel() + " must not be above " + lower.getLabel());
                }
            }
        }
    }

    private static int step(N8nNodeResponse node) {
        return Integer.parseInt(node.getLabel().substring(0, node.getLabel().indexOf('.')));
    }

    @Test
    void numbersTopicsAfterTheirPrerequisitesInListedOrder() {
        N8nNodeResponse heading = labelled("title", "Part one");
        heading.setNodeType("NO_TOPIC_NODE");
        N8nGenRoadmapResponse roadmap = roadmap(
                List.of(heading, labelled("review", "Review"), labelled("base", "Base"),
                        labelled("supply", "7. Supply"), labelled("cost", "Cost"), labelled("elasticity", "Elasticity")),
                edge("base", "supply"), edge("base", "cost"), edge("supply", "elasticity"),
                edge("elasticity", "review"), edge("cost", "review"));

        RoadmapLayoutArranger.numberSteps(roadmap);
        RoadmapLayoutArranger.numberSteps(roadmap);

        // "cost" is listed before "elasticity", so it is taken first once both are ready.
        assertEquals(List.of("Part one", "5. Review", "1. Base", "2. Supply", "3. Cost", "4. Elasticity"),
                roadmap.getNodes().stream().map(N8nNodeResponse::getLabel).toList());
    }

    @Test
    void doesNotNumberACyclicRoadmap() {
        N8nGenRoadmapResponse roadmap = roadmap(List.of(labelled("a", "A"), labelled("b", "B")),
                edge("a", "b"), edge("b", "a"));

        RoadmapLayoutArranger.numberSteps(roadmap);

        assertEquals("A", roadmap.getNodes().get(0).getLabel());
    }

    private static N8nNodeResponse labelled(String id, String label) {
        N8nNodeResponse node = topic(id);
        node.setLabel(label);
        return node;
    }

    private static void assertNoEdgeRunsBehindANode(N8nGenRoadmapResponse roadmap) {
        for (N8nEdgeResponse edge : roadmap.getEdges()) {
            N8nNodeResponse source = node(roadmap, edge.getSource());
            N8nNodeResponse target = node(roadmap, edge.getTarget());
            for (N8nNodeResponse other : roadmap.getNodes()) {
                if (!other.getNodeId().equals(edge.getSource()) && !other.getNodeId().equals(edge.getTarget())) {
                    boolean behind = RoadmapLayoutArranger.runsBehind(box(source), box(target), box(other));
                    assertTrue(!behind,
                            edge.getSource() + ">" + edge.getTarget() + " runs behind " + other.getNodeId());
                }
            }
        }
    }

    private static RoadmapLayoutArranger.Box box(N8nNodeResponse node) {
        NodeStyle style = node.getStyle();
        return new RoadmapLayoutArranger.Box(style.getPosition().getX(), style.getPosition().getY(),
                style.getMeasured().getWidth(), style.getMeasured().getHeight());
    }

    private static N8nNodeResponse node(N8nGenRoadmapResponse roadmap, String id) {
        return roadmap.getNodes().stream().filter(n -> n.getNodeId().equals(id)).findFirst().orElseThrow();
    }

    private static N8nGenRoadmapResponse roadmap(List<N8nNodeResponse> nodes, N8nEdgeResponse... edges) {
        N8nGenRoadmapResponse roadmap = new N8nGenRoadmapResponse();
        roadmap.setNodes(new ArrayList<>(nodes));
        roadmap.setEdges(new ArrayList<>(Arrays.asList(edges)));
        return roadmap;
    }

    private static N8nNodeResponse topic(String id) {
        N8nNodeResponse node = new N8nNodeResponse();
        node.setNodeId(id);
        node.setLabel(id);
        node.setNodeType("TOPIC_NODE");
        Measured measured = new Measured();
        measured.setWidth(200.0);
        measured.setHeight(110.0);
        NodeStyle style = new NodeStyle();
        style.setMeasured(measured);
        node.setStyle(style);
        return node;
    }

    private static N8nEdgeResponse edge(String source, String target) {
        N8nEdgeResponse edge = new N8nEdgeResponse();
        edge.setSource(source);
        edge.setTarget(target);
        return edge;
    }

    private static Position position(N8nGenRoadmapResponse roadmap, String id) {
        return roadmap.getNodes().stream().filter(n -> n.getNodeId().equals(id)).findFirst().orElseThrow()
                .getStyle().getPosition();
    }

    private static void assertNoOverlap(List<N8nNodeResponse> nodes) {
        for (int i = 0; i < nodes.size(); i++) {
            for (int j = i + 1; j < nodes.size(); j++) {
                NodeStyle a = nodes.get(i).getStyle();
                NodeStyle b = nodes.get(j).getStyle();
                boolean apart = a.getPosition().getX() + a.getMeasured().getWidth() <= b.getPosition().getX()
                        || b.getPosition().getX() + b.getMeasured().getWidth() <= a.getPosition().getX()
                        || a.getPosition().getY() + a.getMeasured().getHeight() <= b.getPosition().getY()
                        || b.getPosition().getY() + b.getMeasured().getHeight() <= a.getPosition().getY();
                assertTrue(apart, nodes.get(i).getNodeId() + " overlaps " + nodes.get(j).getNodeId());
            }
        }
    }
}
