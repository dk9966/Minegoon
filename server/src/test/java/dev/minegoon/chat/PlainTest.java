package dev.minegoon.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class PlainTest {

    @Test
    void readsTheViewFromBehind() {
        assertEquals(order("chase", 0, ""), Plain.read("!chase", "Builder", true));
        assertEquals(order("chase", 0, ""), Plain.read("Builder, chase", "Builder", false));
        assertEquals(order("chase", 0, ""), Plain.read("watch in third person", "Builder", false));
        assertEquals(order("chase", 0, ""), Plain.read("!watch 3rd person", "Builder", true));
        assertEquals(order("watch", 0, ""), Plain.read("!watch", "Builder", true));
        assertEquals(order("free", 0, ""), Plain.read("!free", "Builder", true));
    }

    @Test
    void readsABangLine() {
        assertEquals(order("get", 5, "diamond"), Plain.read("!get 5 diamond", "Builder", true));
        assertEquals(order("get", 5, "diamond"), Plain.read("!get diamond 5", "Builder", true));
        assertEquals(order("get", 1, "oak log"), Plain.read("!get oak log", "Builder", true));
    }

    @Test
    void readsAPlainGet() {
        assertEquals(order("get", 5, "diamonds"), Plain.read("get me 5 diamonds", "Builder", false));
        assertEquals(order("get", 3, "iron ingots"), Plain.read("Builder, get me a few iron ingots", "Builder", false));
        assertEquals(order("get", 8, "oak logs"), Plain.read("hey can you grab some oak logs", "Builder", false));
        assertEquals(order("get", 64, "torches"), Plain.read("please fetch a stack of torches", "Builder", false));
        assertEquals(order("get", 2, "cows"), Plain.read("bring me a couple of cows", "Builder", false));
        assertEquals(order("get", 1, "bucket"), Plain.read("fetch a bucket", "Builder", false));
    }

    @Test
    void readsAChore() {
        assertEquals(order("farm", 0, ""), Plain.read("!farm", "Builder", true));
        assertEquals(order("farm", 20, ""), Plain.read("!farm 20", "Builder", true));
        assertEquals(order("farm", 0, ""), Plain.read("Builder, replant the crops", "Builder", false));
        assertEquals(order("farm", 0, ""), Plain.read("harvest my wheat please", "Builder", false));
        assertEquals(order("feed", 0, ""), Plain.read("can you feed the animals", "Builder", false));
        assertEquals(order("feed", 10, ""), Plain.read("breed the cows 10", "Builder", false));
        assertEquals(Optional.empty(), Plain.read("feed the dog before dinner", "Builder", false));
    }

    @Test
    void readsAGive() {
        assertEquals(order("give", Plain.ALL, "carrots"), Plain.read("give me your carrots", "Builder", false));
        assertEquals(order("give", Plain.ALL, "carrots"), Plain.read("give me all your carrots", "Builder", false));
        assertEquals(order("give", Plain.ALL, "oak logs"), Plain.read("Builder, give me oak logs", "Builder", false));
        assertEquals(order("give", 5, "carrots"), Plain.read("give me 5 carrots", "Builder", false));
        assertEquals(order("give", 5, "carrots"), Plain.read("give me 5 of your carrots", "Builder", false));
        assertEquals(order("give", 3, "torches"), Plain.read("can you hand me a few torches", "Builder", false));
        assertEquals(order("give", 1, "bucket"), Plain.read("give me a bucket", "Builder", false));
        assertEquals(order("give", 5, "carrot"), Plain.read("!give carrot 5", "Builder", true));
        assertEquals(order("give", Plain.ALL, ""), Plain.read("give", "Builder", false));
        assertEquals(order("give", Plain.ALL, ""), Plain.read("hand it over", "Builder", false));
        assertEquals(Optional.empty(), Plain.read("give me something", "Builder", false));
    }

    @Test
    void onlyTheBrakesAreControls() {
        assertEquals(true, Plain.isControl("stop", "Builder"));
        assertEquals(true, Plain.isControl("Builder, come here", "Builder"));
        assertEquals(true, Plain.isControl("pause", "Builder"));
        assertEquals(false, Plain.isControl("get me 5 diamonds", "Builder"));
        assertEquals(false, Plain.isControl("protect 20 blocks", "Builder"));
        assertEquals(false, Plain.isControl("Builder, stop mining and get me some wool", "Builder"));
    }

    @Test
    void readsTheOtherCommands() {
        assertEquals(order("come", 0, ""), Plain.read("come here", "Builder", false));
        assertEquals(order("come", 0, ""), Plain.read("can you come to me", "Builder", false));
        assertEquals(order("give", 0, ""), Plain.read("give it to me", "Builder", false));
        assertEquals(order("status", 0, ""), Plain.read("status?", "Builder", false));
        assertEquals(order("inventory", 0, ""), Plain.read("inv", "Builder", false));
        assertEquals(order("effects", 0, ""), Plain.read("!effects", "Builder", true));
        assertEquals(order("effects", 0, ""), Plain.read("effects", "Builder", false));
        assertEquals(order("effects", 0, ""), Plain.read("effect", "Builder", false));
        assertEquals(order("protect", 20, ""), Plain.read("protect 20 blocks", "Builder", false));
        assertEquals(order("protect", 0, ""), Plain.read("protect this area", "Builder", false));
        assertEquals(order("allow", 10, ""), Plain.read("allow 10", "Builder", false));
        assertEquals(order("watch", 0, ""), Plain.read("watch", "Builder", false));
        assertEquals(order("back", 0, ""), Plain.read("back", "Builder", false));
        assertEquals(order("help", 0, ""), Plain.read("help", "Builder", false));
    }

    @Test
    void readsARenameWithItsCapitals() {
        assertEquals(order("rename", 0, "Steve"), Plain.read("!rename Steve", "Builder", true));
        assertEquals(order("rename", 0, "Mr_Dig"), Plain.read("Builder, rename yourself to Mr_Dig", "Builder", false));
        assertEquals(order("rename", 0, "Steve"), Plain.read("please rename to Steve!", "Builder", false));
        assertEquals(order("rename", 0, ""), Plain.read("!rename", "Builder", true));
        assertEquals(order("rename", 0, "Big Steve"), Plain.read("!rename Big Steve", "Builder", true));
    }

    @Test
    void answersToItsNewName() {
        assertEquals(order("come", 0, ""), Plain.read("Mr_Dig, come here", "Mr_Dig", false));
    }

    @Test
    void leavesOrdinaryChatAlone() {
        assertEquals(Optional.empty(), Plain.read("rename the castle gate", "Builder", false));
        assertEquals(Optional.empty(), Plain.read("come look at this", "Builder", false));
        assertEquals(Optional.empty(), Plain.read("bring it back", "Builder", false));
        assertEquals(Optional.empty(), Plain.read("I'm back", "Builder", false));
        assertEquals(Optional.empty(), Plain.read("protect the castle", "Builder", false));
        assertEquals(Optional.empty(), Plain.read("hello there", "Builder", false));
        assertEquals(Optional.empty(), Plain.read("help me find diamonds", "Builder", false));
    }

    @Test
    void bangKeepsACommandThatPlainChatWouldLeave() {
        assertEquals(order("come", 0, ""), Plain.read("!come look at this", "Builder", true));
    }

    private static Optional<Plain.Order> order(String verb, int number, String item) {
        return Optional.of(new Plain.Order(verb, number, item));
    }
}
