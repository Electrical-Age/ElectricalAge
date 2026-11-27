package mods.eln.client.input;

/** 1.21.1 backport: 26.x's typed-character event, built from 1.21.1's (char, modifiers) handler arguments. */
public record CharacterEvent(int codepoint, int modifiers) {
    public boolean isAllowedChatCharacter() {
        return net.minecraft.util.StringUtil.isAllowedChatCharacter((char) codepoint);
    }

    public String codepointAsString() {
        return Character.toString(codepoint);
    }

    public char codepointChar() {
        return (char) codepoint;
    }
}
