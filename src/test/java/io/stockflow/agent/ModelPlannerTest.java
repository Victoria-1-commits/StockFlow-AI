package io.stockflow.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.annotation.Tool;
import static org.junit.jupiter.api.Assertions.*;

class ModelPlannerTest {
    public static class TestTools {
        @Tool(description="Returns a number")
        public int first(int value) { return value+1; }

        @Tool(description="Returns another number")
        public int second(int value) { return value*2; }
    }

    @Test
    void modelChoosesNextToolAfterSeeingPreviousEvidence() throws Exception {
        var requests=new AtomicInteger();
        var json=new ObjectMapper();
        var errors=new ArrayList<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",exchange -> {
            int step=requests.incrementAndGet();
            try {
                var inbound=json.readTree(exchange.getRequestBody());
                if (step==2 && !inbound.path("messages").toString().contains("41")) errors.add("Missing first tool result");
                if (step==3 && !inbound.path("messages").toString().contains("82")) errors.add("Missing second tool result");
                Map<String,Object> message=step<3 ? Map.of("role","assistant","tool_calls",List.of(Map.of(
                    "id","call_"+step,"type","function","function",Map.of("name",step==1 ? "first" : "second",
                    "arguments",step==1 ? "{\"value\":40}" : "{\"value\":41}")))) :
                    Map.of("role","assistant","content","evidence: 82");
                byte[] data=json.writeValueAsBytes(Map.of("id","chatcmpl-test-"+step,"object","chat.completion",
                    "created",1760000000,"model","test-model","choices",List.of(Map.of(
                    "index",0,"message",message,"finish_reason",step<3?"tool_calls":"stop")),
                    "usage",Map.of("prompt_tokens",10,"completion_tokens",10,"total_tokens",20)));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,data.length);
                exchange.getResponseBody().write(data);
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            String endpoint="http://127.0.0.1:"+server.getAddress().getPort();
            ModelPlanner planner=new ModelPlanner("REAL","test-credential",endpoint,"test-model");
            var callbacks=List.of(ToolCallbacks.from(new TestTools()));
            List<String> order=new ArrayList<>();
            String report=planner.run(List.of(new UserMessage("Use both tools to verify the answer")),callbacks,(name,args)->{
                order.add(name);
                return callbacks.stream().filter(tool->tool.getToolDefinition().name().equals(name))
                    .findFirst().orElseThrow().call(args);
            },()->{});
            assertEquals(List.of("first","second"),order);
            assertEquals("evidence: 82",report);
            assertEquals(3,requests.get());
            assertTrue(errors.isEmpty(),errors.toString());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void missingCredentialsSelectMock() {
        assertEquals("MOCK",new ModelPlanner("REAL","","https://api.openai.com","unused").mode());
    }
}
