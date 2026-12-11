package br.com.devbeise.spring_boot_kanban.functional.steps;

import br.com.devbeise.spring_boot_kanban.functional.support.ApiClient;
import br.com.devbeise.spring_boot_kanban.functional.support.ScenarioState;
import br.com.devbeise.spring_boot_kanban.functional.support.StompConnection;
import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.AbstractBrokerMessageHandler;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.support.MessageBuilder;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The real-time board: a member subscribed to /topic/teams/{id}/board sees changes made by others. */
public class BoardSteps {

    private static final Duration TIMEOUT = Duration.ofSeconds(StompConnection.TIMEOUT_SECONDS);

    @Autowired private ApiClient api;
    @Autowired private ScenarioState state;

    /**
     * Used only to wait until the broker has registered a subscription: the simple broker sends no
     * RECEIPT for SUBSCRIBE, so without this a change made right after subscribing could be missed.
     */
    @Autowired @Qualifier("simpleBrokerMessageHandler")
    private AbstractBrokerMessageHandler brokerMessageHandler;

    private final Map<String, BlockingQueue<String>> boardEvents = new HashMap<>();

    @Given("{user} is watching the board of the team {string}")
    public void isWatchingBoard(String name, String teamName) {
        String destination = "/topic/teams/" + state.teamId(teamName) + "/board";
        int subscriptionsBefore = subscriptionCount(destination);

        StompConnection connection = StompConnection.open(api.port(), state.actor(name).accessToken());
        state.rememberConnection(name, connection);
        boardEvents.put(name, connection.subscribe(destination));

        await().atMost(TIMEOUT).until(() -> subscriptionCount(destination) > subscriptionsBefore);
    }

    @Then("{user} receives a {string} event for the task {string} in {string} made by {user}")
    public void receivesBoardEvent(String name, String type, String title, String status, String actor)
            throws InterruptedException {
        BlockingQueue<String> events = boardEvents.get(name);
        assertThat(events).as("%s is watching a board", name).isNotNull();

        String event = events.poll(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        assertThat(event).as("board event received by %s", name).isNotNull();

        assertThat(JsonPath.<String>read(event, "$.type")).isEqualTo(type);
        assertThat(JsonPath.<Number>read(event, "$.taskId").longValue()).isEqualTo(state.taskId(title));
        assertThat(JsonPath.<String>read(event, "$.task.title")).isEqualTo(title);
        assertThat(JsonPath.<String>read(event, "$.task.status")).isEqualTo(status);
        assertThat(JsonPath.<Number>read(event, "$.actorId").longValue()).isEqualTo(state.actor(actor).id());
    }

    private int subscriptionCount(String destination) {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        accessor.setDestination(destination);
        Message<byte[]> probe = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        return ((SimpleBrokerMessageHandler) brokerMessageHandler).getSubscriptionRegistry()
                .findSubscriptions(probe).size();
    }
}
