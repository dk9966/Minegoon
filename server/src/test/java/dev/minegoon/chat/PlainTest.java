package dev.minegoon.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PlainTest {

    private static final List<String> NAMES = List.of("Builder", "minegoon");

    @Test
    void readsTheViewFromBehind() {
        assertEquals(order("chase", 0, ""), Plain.read("!chase", NAMES, true));
        assertEquals(order("chase", 0, ""), Plain.read("Builder, chase", NAMES, false));
        assertEquals(order("chase", 0, ""), Plain.read("watch in third person", NAMES, false));
        assertEquals(order("chase", 0, ""), Plain.read("!watch 3rd person", NAMES, true));
        assertEquals(order("watch", 0, ""), Plain.read("!watch", NAMES, true));
        assertEquals(order("free", 0, ""), Plain.read("!free", NAMES, true));
    }

    @Test
    void readsABangLine() {
        assertEquals(order("get", 5, "diamond"), Plain.read("!get 5 diamond", NAMES, true));
        assertEquals(order("get", 5, "diamond"), Plain.read("!get diamond 5", NAMES, true));
        assertEquals(order("get", 1, "oak log"), Plain.read("!get oak log", NAMES, true));
    }

    @Test
    void readsAPlainGet() {
        assertEquals(order("get", 5, "diamonds"), Plain.read("get me 5 diamonds", NAMES, false));
        assertEquals(order("get", 3, "iron ingots"), Plain.read("Builder, get me a few iron ingots", NAMES, false));
        assertEquals(order("get", 8, "oak logs"), Plain.read("hey can you grab some oak logs", NAMES, false));
        assertEquals(order("get", 64, "torches"), Plain.read("please fetch a stack of torches", NAMES, false));
        assertEquals(order("get", 2, "cows"), Plain.read("bring me a couple of cows", NAMES, false));
        assertEquals(order("get", 1, "bucket"), Plain.read("fetch a bucket", NAMES, false));
    }

    @Test
    void readsAChore() {
        assertEquals(order("farm", 0, ""), Plain.read("!farm", NAMES, true));
        assertEquals(order("farm", 20, ""), Plain.read("!farm 20", NAMES, true));
        assertEquals(order("farm", 0, ""), Plain.read("Builder, replant the crops", NAMES, false));
        assertEquals(order("farm", 0, ""), Plain.read("harvest my wheat please", NAMES, false));
        assertEquals(order("feed", 0, ""), Plain.read("can you feed the animals", NAMES, false));
        assertEquals(order("feed", 10, ""), Plain.read("breed the cows 10", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("feed the dog before dinner", NAMES, false));
    }

    @Test
    void readsAGive() {
        assertEquals(order("give", Plain.ALL, "carrots"), Plain.read("give me your carrots", NAMES, false));
        assertEquals(order("give", Plain.ALL, "carrots"), Plain.read("give me all your carrots", NAMES, false));
        assertEquals(order("give", Plain.ALL, "oak logs"), Plain.read("Builder, give me oak logs", NAMES, false));
        assertEquals(order("give", 5, "carrots"), Plain.read("give me 5 carrots", NAMES, false));
        assertEquals(order("give", 5, "carrots"), Plain.read("give me 5 of your carrots", NAMES, false));
        assertEquals(order("give", 3, "torches"), Plain.read("can you hand me a few torches", NAMES, false));
        assertEquals(order("give", 1, "bucket"), Plain.read("give me a bucket", NAMES, false));
        assertEquals(order("give", 5, "carrot"), Plain.read("!give carrot 5", NAMES, true));
        assertEquals(order("give", Plain.ALL, ""), Plain.read("give", NAMES, false));
        assertEquals(order("give", Plain.ALL, ""), Plain.read("hand it over", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("give me something", NAMES, false));
    }

    @Test
    void onlyTheBrakesAreControls() {
        assertEquals(true, Plain.isControl("stop", NAMES));
        assertEquals(true, Plain.isControl("Builder, come here", NAMES));
        assertEquals(true, Plain.isControl("pause", NAMES));
        assertEquals(false, Plain.isControl("get me 5 diamonds", NAMES));
        assertEquals(false, Plain.isControl("protect 20 blocks", NAMES));
        assertEquals(false, Plain.isControl("Builder, stop mining and get me some wool", NAMES));
    }

    @Test
    void readsTheOtherCommands() {
        assertEquals(order("come", 0, ""), Plain.read("come here", NAMES, false));
        assertEquals(order("come", 0, ""), Plain.read("can you come to me", NAMES, false));
        assertEquals(order("give", 0, ""), Plain.read("give it to me", NAMES, false));
        assertEquals(order("status", 0, ""), Plain.read("status?", NAMES, false));
        assertEquals(order("inventory", 0, ""), Plain.read("inv", NAMES, false));
        assertEquals(order("effects", 0, ""), Plain.read("!effects", NAMES, true));
        assertEquals(order("effects", 0, ""), Plain.read("effects", NAMES, false));
        assertEquals(order("effects", 0, ""), Plain.read("effect", NAMES, false));
        assertEquals(order("protect", 20, ""), Plain.read("protect 20 blocks", NAMES, false));
        assertEquals(order("protect", 0, ""), Plain.read("protect this area", NAMES, false));
        assertEquals(order("allow", 10, ""), Plain.read("allow 10", NAMES, false));
        assertEquals(order("watch", 0, ""), Plain.read("watch", NAMES, false));
        assertEquals(order("back", 0, ""), Plain.read("back", NAMES, false));
        assertEquals(order("help", 0, ""), Plain.read("help", NAMES, false));
        assertEquals(order("mobfarm", 0, ""), Plain.read("!mobfarm", NAMES, true));
    }

    @Test
    void answersToANickname() {
        assertEquals(true, Plain.isControl("yo minegoon come to me", NAMES));
        assertEquals(order("come", 0, ""), Plain.read("Minegoon, come here", NAMES, false));
        assertEquals(order("get", 3, "oak logs"), Plain.read("hey minegoon get me a few oak logs", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("yo minegoon come to me and plant these crops here", NAMES, false));
    }

    @Test
    void readsARenameWithItsCapitals() {
        assertEquals(order("rename", 0, "Steve"), Plain.read("!rename Steve", NAMES, true));
        assertEquals(order("rename", 0, "Mr_Dig"), Plain.read("Builder, rename yourself to Mr_Dig", NAMES, false));
        assertEquals(order("rename", 0, "Steve"), Plain.read("please rename to Steve!", NAMES, false));
        assertEquals(order("rename", 0, ""), Plain.read("!rename", NAMES, true));
        assertEquals(order("rename", 0, "Big Steve"), Plain.read("!rename Big Steve", NAMES, true));
    }

    @Test
    void answersToItsNewName() {
        assertEquals(order("come", 0, ""), Plain.read("Mr_Dig, come here", List.of("Mr_Dig"), false));
    }

    @Test
    void leavesOrdinaryChatAlone() {
        assertEquals(Optional.empty(), Plain.read("rename the castle gate", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("come look at this", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("bring it back", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("I'm back", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("protect the castle", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("hello there", NAMES, false));
        assertEquals(Optional.empty(), Plain.read("help me find diamonds", NAMES, false));
    }

    @Test
    void bangKeepsACommandThatPlainChatWouldLeave() {
        assertEquals(order("come", 0, ""), Plain.read("!come look at this", NAMES, true));
    }

    private static Optional<Plain.Order> order(String verb, int number, String item) {
        return Optional.of(new Plain.Order(verb, number, item));
    }
}
