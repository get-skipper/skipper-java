package com.example;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import io.getskipper.android.SkipperRule;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class AuthTest {
    @Rule public SkipperRule skipper = new SkipperRule();

    @Test
    public void enabled() {}

    /** Disabled by verify.sh: running it fails the build. */
    @Test
    public void disabled() {
        Assert.fail("a disabled test must not run");
    }
}
