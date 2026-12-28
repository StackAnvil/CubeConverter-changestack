package net.pistonmaster.cubeconverter.resource;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TgaTextureTest {
    @Test void paletteRunsKeepStoredColumnsAndAlphaEvenWithARightOrigin() {
        byte[] bytes = {0,1,9,0,0,2,0,32,0,0,0,0,3,0,1,0,8,48,
                1,2,3,4,5,6,7,8, (byte) 129,0,0,1};
        var image = TgaTexture.read(bytes, 3);
        assertArrayEquals(new int[]{0x04030201, 0x04030201, 0x08070605}, image.argb());
        assertThrows(IllegalArgumentException.class, () -> TgaTexture.read(bytes, 2));
        bytes[26] = (byte) 131;
        assertThrows(IllegalArgumentException.class, () -> TgaTexture.read(bytes, 3));
    }

    @Test void bottomRightTexturesFlipRowsAndKeepTheColumnsInFileOrder() {
        byte[] bytes = {0,0,2,0,0,0,0,0,0,0,0,0,2,0,2,0,24,0x10,
                0,0,-1, 0,-1,0, -1,0,0, 0,-1,-1};
        var image = TgaTexture.read(bytes, 4);
        assertArrayEquals(new int[]{0xff0000ff, 0xffffff00, 0xffff0000, 0xff00ff00}, image.argb());
    }

    @Test void upperDescriptorFlagsDoNotPreventReadingTextureRows() {
        byte[] bytes = {0,0,3,0,0,0,0,0,0,0,0,0,1,0,4,0,8,0x60, 1,2,3,4};
        assertArrayEquals(new int[]{0xff010101, 0xff020202, 0xff030303, 0xff040404},
                TgaTexture.read(bytes, 4).argb());
    }
}
