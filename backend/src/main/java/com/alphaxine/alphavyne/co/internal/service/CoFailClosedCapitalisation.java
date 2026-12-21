package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.AssetCapitalisation;
import org.springframework.stereotype.Component;

/** The capitalisation port that ships with Controlling: it refuses. Fixed Assets (W3, w60) registers the real one; callers use the first that answers available(). */
@Component
public class CoFailClosedCapitalisation extends AssetCapitalisation.FailClosed {}
