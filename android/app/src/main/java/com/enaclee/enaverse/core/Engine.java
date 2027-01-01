package com.enaclee.enaverse.core;
import android.content.Context;
import android.os.SystemClock;
import java.util.*;
import java.util.concurrent.*;
import com.enaclee.enaverse.data.Store;
import com.enaclee.enaverse.data.ResearchLedger;
import com.enaclee.enaverse.data.RegimeJournal;
import com.enaclee.enaverse.data.ProspectiveJournal;
import com.enaclee.enaverse.data.ModelAttemptJournal;
import com.enaclee.enaverse.data.ScenarioEventJournal;
import com.enaclee.enaverse.data.ActualModelCohort;
import com.enaclee.enaverse.data.BackgroundResearch;
import com.enaclee.enaverse.data.AutomaticQualification;
import com.enaclee.enaverse.data.ModelLifecycle;
import com.enaclee.enaverse.core.ResearchTaskGraph.State;
import static com.enaclee.enaverse.core.Market.*;
import com.enaclee.enaverse.core.FeedTelemetry.Outcome;
/** Single synchronized writer for market state. Expensive snapshot computation off the socket and UI threads. */
public final class Engine implements AutoCloseable {
    private static final int CAP=4500;
    private final long qualitySessionStarted=System.currentTimeMillis();
    private final Context qualityContext;
    private final Object qualityFileLock=new Object();
    private long lastQualityElapsed=-1;
    private boolean qualityFinalized;
    private volatile String qualityFileStatus="Quality checkpoint: waiting";
    private final com.enaclee.enaverse.data.MarketObservationArchive observationArchive;
    private com.enaclee.enaverse.data.ChartEvidence chartEvidenceCache;
    private long chartEvidenceReadElapsed=-1;private boolean chartEvidencePaired;
    private final Object chartEvidenceLock=new Object();
    private final ChartTape chartTape=new ChartTape();
    private final MarketSampling marketSampling=new MarketSampling();private volatile String livePressureStatus="NOT_OBSERVED";
    // Learning is owned by the single live lane, immutable frames published under Engine monitor.
    private static final class Learner { final AutoScalp model;final FlowContext context=new FlowContext();long generation=-1;Learner(AutoScalp m){model=m;} }
    private final Map<String,Learner> autoLearners=new HashMap<>();
    private long automaticFeatureBucket=-1;private volatile String automaticFeatureStatus="NOT_OBSERVED";
    private long observationMinute=-1;private volatile String observationStatus="Rolling observations: waiting";
    private static class Feed{
        long historyRevision,trainedRevision=-1;
        long tradeEvent,tradeReceived,tradeElapsed; double tradePrice;
        final ArrayDeque<DepthImpact.Result> impacts=new ArrayDeque<>();
        MinuteLab.Result minuteResult;
        final MinuteLab.Ledger minuteAudit=new MinuteLab.Ledger();
        final TargetQuotes targetQuotes=new TargetQuotes();
        long autoGeneration;AutoScalp.Frame autoFrame;FlowContext.Snapshot flowContext;final NavigableSet<Long> disputed=new TreeSet<>();
        final Market market;final ScenarioGuard.Latch scalpInvalidation=new ScenarioGuard.Latch();final LiveMarketState live=new LiveMarketState();final ChartSeries chartSeries=new ChartSeries();final OrderFlow flow=new OrderFlow();final Book book=new Book();final TopBook topBook=new TopBook();final VolumeProfile profile=new VolumeProfile();final Liquidations liquidations=new Liquidations();final NavigableMap<Long,Bar> bars;
        Quote quote,top;Bar forming;String error="Ожидание данных",rest="Ожидание REST",ack="Ожидание подписки",liqAck="Ожидание liquidation";final DerivativeState derivatives=new DerivativeState();final FeedTelemetry telemetry;final InstrumentRegistry instrument=new InstrumentRegistry();final FlowCoverageLedger flowCoverage=new FlowCoverageLedger(System.currentTimeMillis());HistoryProgress historyProgress;String historyProgressStatus="WAITING";
        // Reuse a single immutable display projection per feed until its inputs change.
        private int cachedInterval;
        private long cachedMinute=-1;
        private Bar cachedForming;
        private long formingMatched;
        // Kept only in chart views. Analytics and learning always start a fresh segment.
        private final NavigableMap<Long,OrderFlow.Candle> beforeBreak=new TreeMap<>();
        void saveChartFlow(long now){
            if(flow.thresholdSamples()>0)for(OrderFlow.Candle row:flow.snapshot(now,bars))
                if(row.t+MIN<=now)beforeBreak.put(row.t,row);
            beforeBreak.headMap(now-120*MIN,false).clear();
        }
        List<OrderFlow.Candle> chartFlow(long now,List<OrderFlow.Candle> fresh){
            beforeBreak.headMap(now-120*MIN,false).clear();
            if(beforeBreak.isEmpty())return fresh;
            NavigableMap<Long,OrderFlow.Candle> joined=new TreeMap<>(beforeBreak);
            for(OrderFlow.Candle row:fresh)joined.putIfAbsent(row.t,row);
            return Collections.unmodifiableList(new ArrayList<>(joined.values()));
        }
        private List<ChartSeries.Candle> projected;
        List<ChartSeries.Candle> candles(int interval,long now){
            if(interval<60)return chartSeries.seconds(interval,now);
            if(projected==null||cachedInterval!=interval||cachedMinute!=now/MIN||cachedForming!=forming){
                projected=ChartSeries.minutes(bars,forming,interval,now,disputed);
                cachedInterval=interval;cachedMinute=now/MIN;cachedForming=forming;
            }
            return interval==60?chartSeries.liveMinute(projected,now,formingMatched):projected;
        }
        Feed(Market m,NavigableMap<Long,Bar> b){market=m;bars=b;telemetry=new FeedTelemetry("linear".equals(m.category));}
    }
    public static final class View {
        public final long crossCalculatedAt;
        public final MinuteLab.Result minuteLab;
        public final Set<Long> disputedBars;
        public final FlowContext.Snapshot flowContext;
        public final DepthImpact.Result impact;
        public final List<DepthImpact.Result> impactHistory;
        public final LiveMarketState.Snapshot observed;public final ChartTape.Snapshot tape;public final LivePressure.Result livePressure;public final AutoScalp.Frame autoScalp;
        public final List<MarketContext.ClosedFrame> closedFrames;
        public final LiveCrossContext.Snapshot crossObserved;public final MarketLinkStudy.Result btcLink;
        public final RegimeDetector.Snapshot regime;
        public final List<RegimeJournal.Marker> regimeMarkers;
        public final String regimeStatus;public final String analysisPause;
        public final ScalpStudy.Result scalp;public final FlowResearch.Result micro;public final double breadth;public final boolean scalpJournaled;public final ScenarioGuard.State scenarioState;public final String scalpScore;public final List<ChartSeries.Candle> chartCandles;public final List<OrderFlow.Candle> flow;public final double largeThreshold,flowNextReturn;public final Book.Flow bookFlow;public final Map<String,Double> flowLinks;public final long flowAt;public final Market market;public final Quote quote;public final List<Bar> bars;public final Bar forming;public final String error,rest,ack;public final double mark,index,funding,oi;public final long derivTime;public final DerivativeState.Snapshot derivatives;public final List<FeedTelemetry.Observation> feedHealth;public final InstrumentRegistry.View instrument;public final Structure.Result structure;public final VolumeProfile.Result profile;public final Forecast.Result forecast;public final Map<String,CrossMarket.Edge> cross;public final String score;public final LevelStudy levelStudy;public final Liquidations.Result liquidations;public final PriceActivity.Result priceActivity;public final List<MarketContext.Frame> frames;public final MarketContext.Retest retest;
        View(Feed f,long now,Structure.Result s,Forecast.Result fc,Map<String,CrossMarket.Edge> cross,String score,LevelStudy ls,PriceActivity.Result pa,List<MarketContext.Frame> frames,MarketContext.Retest retest,Map<String,Double> flowLinks,long flowAt,int interval,ScalpStudy.Result scalp,FlowResearch.Result micro,double breadth,boolean journaled,String scalpScore,RegimeDetector.Snapshot regime,List<RegimeJournal.Marker> regimeMarkers,String regimeStatus,Quote visibleQuote,ScenarioGuard.State scenarioState,LiveMarketState.Snapshot observed,LiveCrossContext.Snapshot crossObserved,ChartTape.Snapshot tape,AutoScalp.Frame autoScalp,MarketLinkStudy.Result btcLink,String pause,long crossTime){crossCalculatedAt=crossTime;minuteLab=f.trainedRevision==f.historyRevision?f.minuteResult:null;this.analysisPause=pause;this.btcLink=btcLink;this.autoScalp=autoScalp;this.tape=tape;this.crossObserved=crossObserved;this.observed=observed;this.closedFrames=MarketContext.current(f.bars,now);this.scenarioState=scenarioState;this.regime=regime;this.regimeMarkers=regimeMarkers;this.regimeStatus=regimeStatus;this.scalpJournaled=journaled;this.scalpScore=scalpScore;this.scalp=scalp;this.micro=micro;this.breadth=breadth;market=f.market;chartCandles=f.candles(interval,now);List<OrderFlow.Candle> segment=f.flow.snapshot(now,f.bars);flow=f.chartFlow(now,segment);largeThreshold=f.flow.threshold();bookFlow=f.book.flow(now,SystemClock.elapsedRealtime());livePressure=LivePressure.assess(observed,visibleQuote,f.top,bookFlow,now,SystemClock.elapsedRealtime());flowNextReturn=OrderFlow.nextReturnCorrelation(segment,f.bars,now);quote=visibleQuote;bars=Structure.tail(f.bars,180);forming=f.forming!=null&&f.forming.t+MIN>now?f.forming:null;error=f.error;rest=f.rest;ack=f.ack;instrument=f.instrument.view();
            long elapsed=SystemClock.elapsedRealtime();
            disputedBars=bars.isEmpty()||f.disputed.isEmpty()?Collections.emptySet():
                Collections.unmodifiableSet(new HashSet<>(f.disputed.subSet(bars.get(0).t,true,bars.get(bars.size()-1).t,true)));
            flowContext=f.flowContext;
            impactHistory=Collections.unmodifiableList(new ArrayList<>(f.impacts));
            impact=f.book.impact(now,elapsed,visibleQuote,analysisPause.isEmpty()&&DepthImpact.supported(instrument,now,elapsed));
            feedHealth=f.telemetry.snapshot(SystemClock.elapsedRealtime());derivatives=f.derivatives.snapshot(now);mark=derivatives.get(DerivativeState.Field.MARK).value;index=derivatives.get(DerivativeState.Field.INDEX).value;funding=derivatives.get(DerivativeState.Field.FUNDING).value;oi=derivatives.get(DerivativeState.Field.OPEN_INTEREST).value;derivTime=derivatives.lastPublishedAt;structure=s;profile=f.profile.result(now);forecast=fc;this.cross=cross;this.score=score;levelStudy=ls;liquidations=f.liquidations.result(now);priceActivity=pa;this.frames=frames;this.retest=retest;this.flowLinks=flowLinks;this.flowAt=flowAt;}
        public boolean barsFresh(long now){return !bars.isEmpty()&&now-bars.get(bars.size()-1).t-MIN<=120000&&now>=bars.get(bars.size()-1).t+MIN;}
    }
    private final Map<String,Feed> feeds=new LinkedHashMap<>();private final Map<String,String> wsNotices=new LinkedHashMap<>();private final Map<String,Long> wsNoticeCounts=new LinkedHashMap<>();
    private final LatencyWindow writeLatency=new LatencyWindow(512),snapshotLatency=new LatencyWindow(512);
    // Canonical bar writers serialize disk commit + in-memory publication, never holding the
    // Engine monitor during DB access. Lock order: barCommitLock -> (Store OR Engine, never both).
    private final Object barCommitLock=new Object();
    private final LatencyWindow barWriterWait=new LatencyWindow(512),barPublishWait=new LatencyWindow(512),
        liveSnapshotWait=new LatencyWindow(512),liveSnapshotBuild=new LatencyWindow(512),viewBuild=new LatencyWindow(512),
        flowWriteLatency=new LatencyWindow(256),publicationStoreWait=new LatencyWindow(256),publicationMarketWait=new LatencyWindow(256),publicationMarketHold=new LatencyWindow(256);
    private final java.util.concurrent.atomic.AtomicInteger ingressGaps=new java.util.concurrent.atomic.AtomicInteger();
    private static int categoryBit(String category){return "spot".equals(category)?1:"linear".equals(category)?2:0;}
    public void markIngressGap(String category){int bit=categoryBit(category);ingressGaps.getAndUpdate(x->x|bit);}
    private boolean ingressBlocked(Feed f){return (ingressGaps.get()&categoryBit(f.market.category))!=0;}
    private final Store store;private final ResearchLedger ledger;private final DeviceBudget deviceBudget;private ResearchGraph researchGraph;private String ledgerReport="Архив: ожидание";private final StageMonitor supervisor=new StageMonitor();private final ResearchTaskGraph researchTasks=new ResearchTaskGraph();private final Map<String,Map<String,Double>> flowGraph=new HashMap<>();private long flowAt=0,flowArchived=0,feedEpoch=0;
    private final AgentCoordinator agents=new AgentCoordinator();
    private final FeatureStore sharedFeatures=new FeatureStore();
    private final RegimeJournal regimeJournal;
    private final ModelAttemptJournal modelAttempts;
    private final EvaluationAudit evaluationAudit=new EvaluationAudit();
    private volatile org.json.JSONObject finalNetworkPerformance,lastChartPerformance;
    public org.json.JSONArray learningProgress()throws org.json.JSONException{return autoAudit.progress();}
    public void chartEndpoint(String market,long origin){if(!closed)autoAudit.endpoint(market,origin);}
    public void chartPerformance(org.json.JSONObject metrics){if(!closed){lastChartPerformance=metrics;autoAudit.chart(metrics);}}private volatile String terminationReason="RUNNING_OR_UNKNOWN";
    public void terminationDiagnostics(String reason,org.json.JSONObject network){terminationReason=reason==null?"UNKNOWN":reason;finalNetworkPerformance=network;}
    private final ScenarioEventJournal scenarioEvents;
    private final String scenarioSession=UUID.randomUUID().toString();
    private final AutoScalpAudit autoAudit=new AutoScalpAudit(scenarioSession,System.currentTimeMillis());
    private final ArrayDeque<ScenarioEventJournal.Event> scenarioPending=new ArrayDeque<>();
    private long scenarioSequence,scenarioDropped,scenarioRecorded;
    private volatile String scenarioEventStatus="Scenario events: waiting";
    private long endedOrigin=-1;private boolean scenarioFinalized;
    private final Object scenarioFlushLock=new Object();
    private final ActualModelCohort actualCohort;
    private final BackgroundResearch backgroundResearch;
    private volatile Map<String,ActualCohortPlan> actualPlans=Collections.emptyMap();
    private long nextResearchPoll;
    private String countedCohort;
    private volatile int confirmedShadow;
    public String backgroundResearchStatus(){
        if(backgroundResearch==null)return "";
        String status=backgroundResearch.status();
        return backgroundResearch.enabled()&&lifecyclePlan!=null?status+"\n"+lifecycleStatus:status;
    }
    private final HypothesisScheduler hypothesisScheduler;
    private final com.enaclee.enaverse.data.ModelLifecycle lifecycle;
    private volatile ModelLifecycle.Plan lifecyclePlan;
    private volatile String lifecycleStatus="L10 · ожидание";
    private final Map<String,Long> attemptMinutes=new HashMap<>();private final Map<String,Set<String>> attemptStates=new HashMap<>();
    private volatile String attemptStatus="Model input audit: ожидание",cohortStatus="Actual cohort: ожидание";
    private final ProspectiveJournal prospectiveJournal;private final ProspectivePlan prospectivePlan;private long prospectiveAttempt=-1;
    private String regimeId="",regimeStatus="Ожидание выбранного рынка";private long regimeGeneration,regimeAttempt=-1;
    private RegimeDetector.Snapshot regimeCurrent;
    private List<RegimeJournal.Marker> regimeMarkers=Collections.emptyList();
    private final java.util.concurrent.atomic.AtomicBoolean featureBusy=new java.util.concurrent.atomic.AtomicBoolean();
    private final Map<String,MarketLinkStudy.Result> btcLinks=new HashMap<>();
    private final Map<String,Structure.Result> structures=new HashMap<>();
    private final Map<String,Forecast.Result> forecasts=new HashMap<>();
    private final Map<String,Map<String,CrossMarket.Edge>> correlations=new HashMap<>();
    private final Map<String,LevelStudy> studies=new HashMap<>();private final Map<String,PriceActivity.Result> activities=new HashMap<>();private final Map<String,List<MarketContext.Frame>> frames=new HashMap<>();private final Map<String,MarketContext.Retest> retests=new HashMap<>();
    private final Map<String,String> scores=new HashMap<>();
    private final Map<String,Long> published=new HashMap<>();
    private long scalpGeneration=0;private String qualityReport="Качество M1: ожидание",cacheReport="",experienceReport="Опыт: ожидание данных",hypothesisReport="Гипотеза: ожидание данных",graphReport="Граф: ожидание данных";private String scalpId="";private ScalpStudy.Result scalpResult;private FlowResearch.Result microResult;private long scalpAttempt=0,scalpEnd=-1,scalpPublished=-1;private String scalpScore="0 оценённых прогнозов CScalp";private long computeMs=0,computeCount=0,lastComputedAt=0;
    private long revision=0,computed=-1;private volatile boolean closed=false;private String computeError="",discovery="6 криптоактивов · 12 потоков";
    private volatile Runnable listener=()->{};
    public Engine(Context c){this(c,"enacore7.db","research-evidence.db");}
    public static final class StartFailure extends RuntimeException {
        public final boolean drained;
        StartFailure(RuntimeException cause,boolean drained){super(cause);this.drained=drained;}
    }
    Engine(Context c,String marketDb,String evidenceDb){
        ArrayDeque<AutoCloseable> opened=new ArrayDeque<>();
        try{
        qualityContext="enacore7.db".equals(marketDb)?c.getApplicationContext():null;
        observationArchive="enacore7.db".equals(marketDb)?new com.enaclee.enaverse.data.MarketObservationArchive(c,com.enaclee.enaverse.data.MarketObservationArchive.NAME):null;
        if(observationArchive!=null)opened.push(observationArchive);
        store=new Store(c.getApplicationContext(),marketDb);
        if(store!=null)opened.push(store);
        ledger=new ResearchLedger(c.getApplicationContext(),evidenceDb);
        if(ledger!=null)opened.push(ledger);
        regimeJournal=new RegimeJournal(c.getApplicationContext(),"enacore7.db".equals(marketDb)?"regime-observed.db":marketDb+".regime");
        if(regimeJournal!=null)opened.push(regimeJournal);
        deviceBudget=new DeviceBudget(c.getApplicationContext());
        prospectiveJournal=new ProspectiveJournal(c.getApplicationContext(),"enacore7.db".equals(marketDb)?ProspectiveJournal.NAME:marketDb+".prospective");
        if(prospectiveJournal!=null)opened.push(prospectiveJournal);
        prospectivePlan=prospectiveJournal.plan();
        modelAttempts=new ModelAttemptJournal(c.getApplicationContext(),"enacore7.db".equals(marketDb)?ModelAttemptJournal.NAME:marketDb+".attempts");
        if(modelAttempts!=null)opened.push(modelAttempts);
        scenarioEvents=new ScenarioEventJournal(c.getApplicationContext(),"enacore7.db".equals(marketDb)?ScenarioEventJournal.NAME:marketDb+".scenario-events");
        if(scenarioEvents!=null)opened.push(scenarioEvents);
        actualCohort=new ActualModelCohort(c.getApplicationContext(),"enacore7.db".equals(marketDb)?ActualModelCohort.NAME:marketDb+".actual-cohort");
        if(actualCohort!=null)opened.push(actualCohort);
        backgroundResearch=qualityContext==null?null:new BackgroundResearch(qualityContext);
        if(backgroundResearch!=null)opened.push(backgroundResearch);
        actualPlans=actualCohort.manualPlans();
        hypothesisScheduler="enacore7.db".equals(marketDb)?new HypothesisScheduler(c,marketDb,com.enaclee.enaverse.data.HypothesisJournal.NAME):null;
        if(hypothesisScheduler!=null)opened.push(hypothesisScheduler);
        lifecycle="enacore7.db".equals(marketDb)?new com.enaclee.enaverse.data.ModelLifecycle(c.getApplicationContext()):null;
        if(lifecycle!=null)opened.push(lifecycle);
        lifecyclePlan=lifecycle==null?null:lifecycle.plan();
        for(Market m:Market.activeDefaults())add(m);
        agents.start(this::captureLivePressure,()->{try{calculate();}catch(Exception e){synchronized(this){if(!closed)computeError=e.getClass().getSimpleName()+": "+e.getMessage();}changed();}},
            ()->researchTasks.runObserved(deviceBudget::sample,this::computeProspective,this::computeRegime,this::computeLifecycleShadow,this::computeScalp,()->{computeHypothesisRetest();captureAutomaticFeatures();}),
            ()->{try{computeFlow();}catch(RuntimeException ex){synchronized(this){if(!closed)computeError="Flow: "+ex.getMessage();}changed();}captureObservationArchive();flushScenarioEvents();compactPressureArchive();checkpointQuality();},deviceBudget::sample);
        agents.scheduleMinutes(this::trainNextMinute,deviceBudget::sample);
        }catch(RuntimeException cause){
            closed=true;agents.close();
            boolean drained=agents.terminated();
            if(drained)while(!opened.isEmpty()){
                try{opened.pop().close();}
                catch(Exception close){drained=false;cause.addSuppressed(close);}
            }
            throw new StartFailure(cause,drained);
        }
    }
    private volatile boolean storagePaused,resourcePaused;
    private long nextStorageCheck;
    private boolean warmed;
    private void captureLivePressure(){
        if(qualityContext==null||closed||Thread.currentThread().isInterrupted())return;
        final String id;final long generation,prepareAt=System.currentTimeMillis();
        synchronized(this){
            if(closed)return;
            autoLearners.keySet().retainAll(feeds.keySet());
            id=marketSampling.next(feeds.keySet(),SystemClock.elapsedRealtime());
            if(id==null)return;generation=feeds.get(id).autoGeneration;
        }
        // All markets pause equally under severe pressure; elapsed gaps remain explicit.
        long clock=SystemClock.elapsedRealtime();
        if(clock>=nextStorageCheck){
            storagePaused=!DeviceBudget.canArchive(DeviceBudget.usableBytes(qualityContext.getFilesDir()),storagePaused);
            nextStorageCheck=clock+(storagePaused?10000:1000);
        }
        resourcePaused=deviceBudget.sample()>=2;
        if(storagePaused||resourcePaused){
            livePressureStatus=storagePaused?"PAUSED_STORAGE":"PAUSED_RESOURCE_PRESSURE";
            Learner learner=autoLearners.get(id);if(learner!=null)learner.model.breakContinuity();
            synchronized(this){Feed f=feeds.get(id);if(f!=null){f.autoFrame=null;f.flowContext=null;}}
            autoAudit.pause(id,storagePaused);return;
        }
        long captureStart=System.nanoTime();autoAudit.attempt(id,prepareAt);String phase="WARM_START";
        try{
            if(!warmed){
                List<String> ids=new ArrayList<>();for(Market m:markets())ids.add(m.id);
                Map<String,AutoScalp> models=com.enaclee.enaverse.data.LivePressureArchive.warmMarkets(qualityContext,ids,prepareAt);
                for(Map.Entry<String,AutoScalp> entry:models.entrySet()){
                    autoLearners.put(entry.getKey(),new Learner(entry.getValue()));autoAudit.restored(entry.getKey(),entry.getValue().memoryStatus());
                }
                warmed=true;
            }
            Learner state=autoLearners.get(id);
            if(state==null){
                state=new Learner(com.enaclee.enaverse.data.LivePressureArchive.warmStart(qualityContext,id,prepareAt,scenarioSession));
                autoLearners.put(id,state);
            }
            AutoScalp learner=state.model;
            // At most the 32 subscribed markets; no selection-driven eviction/replay churn.
            phase="SNAPSHOT";
            // Read disk before obtaining the decision snapshot. No stale first sample after warm-start.
            final TargetQuotes.Batch targetQuotes;
            final long now,elapsed;final Quote q,l1;final LiveMarketState.Snapshot observed;final LivePressure.Result result;final boolean instrumentReady,blocked,uncertain;final LiveCrossContext.Snapshot cross;final LivePressure.Liquidity liquidity;final MarketLinkStudy.Result link;final DepthImpact.Result impact;
            long lockStart=System.nanoTime();
            synchronized(this){
                liveSnapshotWait.add(System.nanoTime()-lockStart);long buildStart=System.nanoTime();
                now=System.currentTimeMillis();elapsed=SystemClock.elapsedRealtime();
                Feed f=feeds.get(id);
                if(closed||Thread.currentThread().isInterrupted()||f==null||generation!=f.autoGeneration){autoAudit.skip();return;}
                blocked=ingressBlocked(f);uncertain=f.flow.tradesUncertain(now);
                q=freshQuote(f,now);l1=blocked?null:f.top;
                observed=f.live.snapshot(q,now,elapsed,blocked||uncertain);
                result=LivePressure.assess(observed,q,l1,f.book.flow(now,elapsed),now,elapsed);
                instrumentReady=f.instrument.view().confirmed(now,elapsed);cross=crossObserved(f,now,elapsed);link=btcLinks.get(id);
                impact=f.book.impact(now,elapsed,q,!blocked&&DepthImpact.supported(f.instrument.view(),now,elapsed));
                liquidity=instrumentReady&&!ingressBlocked(f)?LivePressure.liquidity(f.book.levels(now,elapsed),now,elapsed):null;
                if(blocked||!instrumentReady||generation!=state.generation)f.targetQuotes.clear();
                targetQuotes=f.targetQuotes.snapshot(now);
                liveSnapshotBuild.add(System.nanoTime()-buildStart);
            }
            if(blocked||!instrumentReady||generation!=state.generation)learner.breakContinuity();
            double labelMid=instrumentReady&&q!=null&&observed.freshQuote&&q.publishedAt<=now&&q.age(now,elapsed)<=2000?q.mid():Double.NaN;
            AutoScalp.Sample sample=Market.positive(labelMid)?AutoScalp.Sample.from(result,q,observed,cross):null;
            phase="DECISION";AutoScalp.Frame frame=learner.step(now,sample,labelMid,false,liquidity,targetQuotes);
            AutoScalpAudit.InputGap gap=sample==null?AutoScalpAudit.inputGap(instrumentReady,blocked,uncertain,result):null;
            phase="FLOW_CONTEXT";
            FlowContext.Snapshot context=state.context.observe(now,generation,result,observed,cross,liquidity,instrumentReady&&!blocked&&!uncertain);
            phase="ARCHIVE";
            boolean retained=com.enaclee.enaverse.data.LivePressureArchive.append(qualityContext,scenarioSession,id,result,q,l1,observed,frame,generation,cross,labelMid,link!=null&&link.fresh(now)?link:null,impact,gap,context);
            autoAudit.saved(id,generation,frame,System.nanoTime()-captureStart,!retained,gap);
            phase="POST_ARCHIVE";
            state.generation=generation;
            synchronized(this){Feed f=feeds.get(id);if(!closed&&f!=null&&generation==f.autoGeneration&&System.currentTimeMillis()-now<=AutoScalp.MAX_GAP){
                f.autoFrame=frame;f.flowContext=context;
                if(!f.impacts.isEmpty()&&now<=f.impacts.peekLast().evaluatedAt)f.impacts.clear();
                f.impacts.addLast(impact);
                while(f.impacts.size()>64||now-f.impacts.peekFirst().evaluatedAt>5*MIN)f.impacts.removeFirst();
            }}
            livePressureStatus="SAVED "+id+" "+now+" · "+learner.memoryStatus();changed();
            // Commit learning only after the raw observation was successfully archived.
            if(frame.outcomes.stream().anyMatch(o->!o.forecast.rolling&&o.forecast.horizon==AutoScalp.PRIMARY&&"MATURED".equals(o.status))){
                try{com.enaclee.enaverse.data.AutoScalpMemory.save(qualityContext,id,learner,now);livePressureStatus+=" · memory saved";autoAudit.memorySaved(id);}
                catch(Exception ex){livePressureStatus+=" · memory write failed "+ex.getClass().getSimpleName();autoAudit.failure(now,id,generation,"MEMORY",ex);}
            }
        }catch(Exception ex){
            if(!DeviceBudget.canArchive(DeviceBudget.usableBytes(qualityContext.getFilesDir()),false)){storagePaused=true;nextStorageCheck=SystemClock.elapsedRealtime()+10000;}
            autoAudit.failure(System.currentTimeMillis(),id,generation,phase,ex);autoLearners.remove(id);synchronized(this){Feed f=feeds.get(id);if(f!=null){f.autoFrame=null;f.flowContext=null;}}livePressureStatus="FAILED "+ex.getClass().getSimpleName();}
    }
    private int minuteCursor;
    private final LatencyWindow minuteCost=new LatencyWindow(128);
    private long minuteRuns,minuteRejected;
    private void trainNextMinute(){trainNextMinute(System::currentTimeMillis);}
    void trainNextMinute(java.util.function.LongSupplier clock){
        final Feed feed;final long version;final Bar[] bars;final Set<Long> conflicts;
        long start=System.nanoTime(),now=clock.getAsLong();
        synchronized(this){
            if(closed||feeds.isEmpty())return;
            List<Feed> list=new ArrayList<>(feeds.values());
            Feed candidate=null;
            for(int i=0;i<list.size();i++){
                minuteCursor%=list.size();
                Feed f=list.get(minuteCursor++);
                if(f.historyRevision==f.trainedRevision||f.bars.isEmpty())continue;
                long end=f.bars.lastKey()+MIN;
                if(now>=end&&now<end+MIN&&f.instrument.view().confirmed(now,SystemClock.elapsedRealtime())){
                    candidate=f;break;
                }
            }
            if(candidate==null)return;
            feed=candidate;version=feed.historyRevision;
            bars=feed.bars.values().toArray(new Bar[0]);conflicts=new HashSet<>(feed.disputed);
        }
        MinuteLab.Result result=MinuteLab.train(bars,conflicts,now);
        synchronized(this){
            minuteRuns++;minuteCost.add(System.nanoTime()-start);
            long published=clock.getAsLong();
            if(closed||Thread.currentThread().isInterrupted()||feed!=feeds.get(feed.market.id)
                ||feed.historyRevision!=version||published<now||published>=bars[bars.length-1].t+2*MIN
                ||!feed.instrument.view().confirmed(published,SystemClock.elapsedRealtime())){minuteRejected++;return;}
            feed.minuteAudit.accept(result,published,feed.bars,feed.disputed);
            feed.minuteResult=result;feed.trainedRevision=version;
        }
        changed();
    }
    /** Only the research lane writes these snapshots. The analytics lane reads the
     * immutable per-market map without waiting for report generation or store I/O. */
    private State computeLifecycleShadow()throws Exception{
        if(closed||Thread.currentThread().isInterrupted())return State.CANCELLED;
        if(lifecycle==null)return State.NO_PLAN;
        try{
            long clock=SystemClock.elapsedRealtime();
            if(clock>=nextResearchPoll){
                nextResearchPoll=clock+10000;
                actualPlans=backgroundResearch.tick(store,actualCohort,lifecycle,markets(),deviceBudget.sample());
                cohortStatus=backgroundResearch.status();
                lifecyclePlan=lifecycle.plan();
            }
            ModelLifecycle.Plan p=lifecyclePlan;
            if(p==null){countedCohort=null;confirmedShadow=0;lifecycleStatus="Нет плана теневой проверки";return State.NO_PLAN;}
            if(!p.id.equals(countedCohort))confirmedShadow=0;
            if(!com.enaclee.enaverse.BuildConfig.SOURCE_SHA.equals(p.build)){
                lifecycleStatus="Сборка изменилась, запись остановлена";
                return State.DATA_UNAVAILABLE;
            }
            if(!backgroundResearch.enabled()&&AutomaticQualification.automatic(lifecycle,p)){
                lifecycleStatus="Теневая проверка приостановлена";
                return State.RESOURCE_DEFERRED;
            }
            if(!p.id.equals(countedCohort)){
                confirmedShadow=lifecycle.confirmedPredictions(p);
                countedCohort=p.id;
            }
            long now=System.currentTimeMillis(),origin=now/MIN*MIN;
            String title="Теневая проверка · "+p.market+" +"+p.horizon+" мин";
            String count=" · подтверждено "+confirmedShadow;
            if(!p.slot(origin)||now-origin<5000||now-origin>30000){
                lifecycleStatus=title+count+(now>=p.end?" · ждём итоги":" · ждём следующее окно");
                return State.WAITING_WINDOW;
            }
            String receipt=lifecycle.observationState(p,origin);
            boolean pending="UNOBSERVED".equals(receipt);
            if(pending){
                final RegimeDetector.Snapshot regime;
                synchronized(this){regime=regimeCurrent;}
                lifecycle.observe(store,p,regime);
                receipt=lifecycle.observationState(p,origin);
            }
            if("INVALID".equals(receipt))throw new IllegalStateException("Повреждена запись теневой проверки");
            if(!"CONFIRMED".equals(receipt)){
                lifecycleStatus=title+count+("ABSTAINED".equals(receipt)?" · модель пропустила окно":" · нет подтверждения");
                return State.DATA_UNAVAILABLE;
            }
            if(pending)confirmedShadow++;
            lifecycleStatus=title+" · подтверждено "+confirmedShadow;
            return pending?State.RECORDED:State.ALREADY_RECORDED;
        }catch(Exception e){
            lifecycleStatus="Теневая проверка · ошибка "+e.getClass().getSimpleName();
            throw e;
        }
    }
    /** Repeating cohorts must not permanently starve hypothesis retests or feature capture. */
    private boolean reservedObservationWindow(long now,String build){
        for(ActualCohortPlan p:actualPlans.values()){
            if(!build.equals(p.build)||now<p.start-MIN||now>=p.end)continue;
            long next=(now/p.step+1)*p.step;
            if(p.slot(now/MIN*MIN)||next-now<=MIN)return true;
        }
        ModelLifecycle.Plan p=lifecyclePlan;
        if(p==null||!build.equals(p.build)||now<p.start-MIN||now>=p.end)return false;
        return p.slot(now/MIN*MIN)||(now/ModelLifecycle.STEP+1)*ModelLifecycle.STEP-now<=MIN;
    }
    private void computeHypothesisRetest(){
        if(hypothesisScheduler==null||closed||Thread.currentThread().isInterrupted())return;
        final String market;synchronized(this){market=scalpId.isEmpty()?regimeId:scalpId;}
        // No Engine monitor held during SQLite snapshot or numerical work.
        long now=System.currentTimeMillis();String build=com.enaclee.enaverse.BuildConfig.SOURCE_SHA;
        // Preserve the registered prospective cohort and the next observation window.
        if(prospectivePlan!=null&&build.equals(prospectivePlan.build)&&now<prospectivePlan.end||reservedObservationWindow(now,build))return;
        hypothesisScheduler.tick(market,deviceBudget.sample(),now);
    }
    private void captureAutomaticFeatures(){
        if(qualityContext==null||closed||Thread.currentThread().isInterrupted()||deviceBudget.sample()!=0)return;
        long now=System.currentTimeMillis(),bucket=now/(5*MIN);String build=com.enaclee.enaverse.BuildConfig.SOURCE_SHA;
        if(prospectivePlan!=null&&build.equals(prospectivePlan.build)&&now<prospectivePlan.end||reservedObservationWindow(now,build))return;
        final String id;
        synchronized(this){if(closed||bucket<=automaticFeatureBucket||ingressGaps.get()!=0||regimeId.isEmpty())return;Feed f=feeds.get(regimeId);if(f==null||freshQuote(f,now)==null||ResearchActivityPolicy.classify(f.bars,now)!=ResearchActivityPolicy.State.ACTIVE)return;id=regimeId;automaticFeatureBucket=bucket;}
        try{
            FeatureFrame result=features(id);
            if(closed||Thread.currentThread().isInterrupted())return;
            com.enaclee.enaverse.data.AutomaticFeatureArchive.save(qualityContext,result);automaticFeatureStatus="SAVED "+id+" "+result.decision;
        }catch(Exception ex){automaticFeatureStatus="FAILED "+ex.getClass().getSimpleName();}
    }
    private void computeProspective(){
        ProspectivePlan p=prospectivePlan;if(p==null||!p.build.equals(com.enaclee.enaverse.BuildConfig.SOURCE_SHA))return;
        long now=System.currentTimeMillis(),origin=now/MIN*MIN;
        if(!p.window(origin,now)||prospectiveAttempt>=origin)return;
        synchronized(this){if(closed)return;Feed f=feeds.get(p.market);if(f==null||f.instrument.view().blocksResearch(now))return;}
        prospectiveAttempt=origin;
        synchronized(store){
            if(closed||Thread.currentThread().isInterrupted()||store.hasTargetWindow(p.market,origin,ProspectivePlan.HORIZON))return;
            ReplayWindow frame=store.replayWindow(p.market,now,ProspectivePlan.LOOKBACK);
            ProspectivePlan.Prediction prediction=p.predict(frame);
            if(prediction!=null&&!closed&&!Thread.currentThread().isInterrupted())prospectiveJournal.commit(prediction);
        }
    }
    public synchronized void requestRegime(String id){
        String next=id!=null&&feeds.containsKey(id)?id:"";
        if(!next.equals(regimeId)){chartTape.select(next);regimeId=next;regimeGeneration++;regimeAttempt=-1;regimeCurrent=null;regimeMarkers=Collections.emptyList();regimeStatus="Ожидание нового наблюдения";}
    }
    private void computeRegime()throws org.json.JSONException{
        final String id;final long now,origin,generation,epoch;final double spread;final RegimeDetector.Snapshot prior;
        synchronized(this){
            Feed f=feeds.get(regimeId);if(closed||f==null)return;
            now=System.currentTimeMillis();origin=now/MIN*MIN;
            // Do not fill missed minutes or repeatedly count the same completed bar.
            if(now-origin<5000||now-origin>30000||regimeAttempt>=origin)return;
            regimeAttempt=origin;id=regimeId;generation=regimeGeneration;epoch=feedEpoch;prior=regimeCurrent;
            Quote q=freshQuote(f,now);spread=q==null||q.publishedAt>now||f.instrument.view().blocksResearch(now)?Double.NaN:(q.ask-q.bid)/q.mid()*10000;
        }
        ReplayWindow input;
        synchronized(store){if(closed)return;input=store.replayWindow(id,now,RegimeDetector.LOOKBACK);}
        RegimeDetector.Observation observed=supervisor.run(StageMonitor.Task.REGIME,()->RegimeDetector.observe(input,spread,true));
        if(observed==null)return;
        long at=System.currentTimeMillis();
        if(at<now||at>=origin+MIN||Thread.currentThread().isInterrupted())return;
        RegimeDetector.Snapshot next=RegimeDetector.advance(prior,observed,at,"LIVE_OBSERVED");
        synchronized(this){
            if(closed||generation!=regimeGeneration||epoch!=feedEpoch||!id.equals(regimeId)||!feeds.containsKey(id))return;
            boolean saved=regimeJournal.append(next);
            regimeMarkers=regimeJournal.markers(id);
            if(saved){regimeCurrent=next;regimeStatus="OBSERVED_STATE · запись сохранена";}
            else{regimeCurrent=null;regimeStatus="Повторная или более ранняя минута; архив не изменён";}
        }changed();
    }
    public synchronized org.json.JSONObject regimeState(String id,long now)throws org.json.JSONException{
        if(closed||!feeds.containsKey(id))throw new IllegalArgumentException("Unknown active market");
        RegimeDetector.Snapshot s=id.equals(regimeId)?regimeCurrent:null;
        return new org.json.JSONObject().put("status",s==null?"NOT_OBSERVED":now<s.publishedAt||now-s.publishedAt>2*MIN?"STALE":"OBSERVED_STATE").put("market",id).put("snapshot",s==null?org.json.JSONObject.NULL:s.json()).put("note","Selected-market minute observations only; no new observation is manufactured by reading");
    }
    public synchronized void requestScalp(String id){String next=id!=null&&feeds.containsKey(id)?id:"";if(!next.equals(scalpId)){endScenario("SELECTION_CHANGED",System.currentTimeMillis());Feed old=feeds.get(scalpId);if(old!=null&&scalpResult!=null&&scalpResult.available())old.scalpInvalidation.invalidate(scalpResult.origin,ScenarioGuard.State.SELECTION_CHANGED);scalpGeneration++;endedOrigin=-1;scalpId=next;scalpResult=null;microResult=null;scalpPublished=-1;scalpScore="0 оценённых прогнозов CScalp";scalpAttempt=0;scalpEnd=-1;experienceReport="Опыт: ожидание данных";hypothesisReport="Гипотеза: ожидание данных";graphReport="Граф: ожидание данных";researchGraph=null;ledgerReport="Архив: ожидание";}}
    public synchronized List<Market> researchMarkets(){List<Market> out=new ArrayList<>();Feed f=feeds.get(scalpId);if(f!=null){out.add(f.market);Feed peer=feeds.get(researchPeer(f.market));if(peer!=null)out.add(peer.market);}return out;}
    static String researchPeer(Market m){if(m.asset.equals("GOLD")){if(m.symbol.startsWith("PAXG"))return (m.category.equals("spot")?"linear:":"spot:")+"PAXGUSDT";if(m.category.equals("spot"))return "linear:XAUTUSDT";return "spot:XAUTUSDT";}return (m.category.equals("spot")?"linear:":"spot:")+m.symbol;}
    public long oldestStored(String id){synchronized(store){return closed?0:store.oldest(id);}}
    public void archiveResearch(String id,List<Bar> bars,long received,long published){archiveHistoryPage(id,bars,received,published);}
    public boolean archiveHistoryPage(String id,List<Bar> bars,long received,long published){
        synchronized(this){if(closed||!feeds.containsKey(id))return false;}
        // Archive-only DB I/O must not hold the Engine monitor. Do not reacquire it from the store lock.
        Store.WriteResult saved;
        synchronized(store){if(closed)return false;saved=store.writeObserved(id,bars,Store.BarSource.REST_RESEARCH,received,published);}
        if(!saved.conflicting.isEmpty())synchronized(this){
            Feed f=feeds.get(id);if(!closed&&f!=null)for(long t:saved.conflicting)if(f.bars.containsKey(t)&&f.disputed.add(t)){revision++;f.projected=null;f.historyRevision++;f.minuteAudit.invalidate();}
        }
        return !closed;
    }
    public int historySlotCount(String id,long start,long end){
        synchronized(store){if(closed)throw new IllegalStateException("Engine stopped");return store.historySlotCount(id,start,end);}
    }
    public synchronized void historyProgress(String id,HistoryProgress p,String status){
        Feed f=feeds.get(id);if(closed||f==null)return;if(p!=null)f.historyProgress=p;f.historyProgressStatus=status;
    }
    public String historyCoverage(String id,long start,long end){
        synchronized(store){if(closed)throw new IllegalStateException("Engine stopped");return store.historyCoverage(id,start,end);}
    }
    private void addAttempt(List<ModelAttemptJournal.Event> out,String family,String id,String status,String model,long now,long origin,long at,int train,int test,double anchor,double[] low,double[] mid,double[] high,TrainingMembership membership){
        evaluationAudit.decision(EvaluationAudit.Family.valueOf(family),status);
        try{
            if(at<now){evaluationAudit.decision(EvaluationAudit.Family.valueOf(family),"CLOCK_REVERSED");return;}
            ModelAttemptJournal.Event e=new ModelAttemptJournal.Event(family,id,status,model,now,origin,at,train,test,"PUBLISHED".equals(status)?ModelInputIdentity.output(anchor,low,mid,high):null,membership);
            String key=family+":"+id;
            if(!Objects.equals(attemptMinutes.get(key),e.slot())){
                if(attemptMinutes.size()>=128&&!attemptMinutes.containsKey(key)){attemptMinutes.clear();attemptStates.clear();}
                attemptMinutes.put(key,e.slot());attemptStates.put(key,new HashSet<>());
            }
            if(attemptStates.get(key).add(e.status))out.add(e);
        }catch(RuntimeException ex){attemptStatus="Model input audit: "+ex.getClass().getSimpleName()+" (возможен пропуск)";}
    }
    private ModelInputIdentity captureIdentity(Map<String,Market> catalog,Map<String,NavigableMap<Long,Bar>> history,long now){
        try{return ModelInputIdentity.capture(catalog,history,now);}catch(RuntimeException ex){attemptStatus="Model input audit: "+ex.getClass().getSimpleName();return null;}
    }
    private synchronized void releaseFailedAttemptKeys(List<ModelAttemptJournal.Event> events){
        // A failed sidecar write must not suppress a later observation in the same slot.
        for(ModelAttemptJournal.Event e:events){String key=e.family+":"+e.market;if(Objects.equals(attemptMinutes.get(key),e.slot())){Set<String> states=attemptStates.get(key);if(states!=null)states.remove(e.status);}}
    }
    private void persistAttempts(List<ModelAttemptJournal.Event> events,ModelInputIdentity input){
        if(events.isEmpty())return;
        EvaluationAudit.Family family=EvaluationAudit.Family.valueOf(events.get(0).family);
        if(closed||Thread.currentThread().isInterrupted()){releaseFailedAttemptKeys(events);evaluationAudit.write(family,events.size(),false,true);return;}
        Map<String,ActualCohortPlan> plans=actualPlans;
        try{
            if(!plans.isEmpty())synchronized(actualCohort){
                if(!closed)for(ModelAttemptJournal.Event e:events){
                    ActualCohortPlan plan=plans.get(e.market);
                    if(plan!=null&&(backgroundResearch==null||backgroundResearch.allows(plan)))
                        actualCohort.observe(plan,e,input);
                }
            }
        }
        catch(RuntimeException ex){cohortStatus="Actual cohort: "+ex.getClass().getSimpleName()+" (возможен пропуск)";}
        try{
            if(input==null)throw new IllegalStateException("Input identity unavailable");
            synchronized(modelAttempts){if(closed){evaluationAudit.write(family,events.size(),false,true);return;}modelAttempts.append(events,input);}
            evaluationAudit.write(family,events.size(),true,false);attemptStatus="Model input audit: сохранены наблюдения";
        }catch(RuntimeException ex){releaseFailedAttemptKeys(events);evaluationAudit.write(family,events.size(),false,false);attemptStatus="Model input audit: "+ex.getClass().getSimpleName()+" (возможен пропуск; повтор разрешён)";}
    }
    /** Legacy publication admission: wait for Store before taking Engine, never the reverse.
     * The final atomic transaction still holds both for correctness. Non-writing decisions
     * only need the market monitor. No callbacks to external code inside this gate. */
    <T> T publicationAdmission(boolean mayWrite,java.util.function.Supplier<T> action){
        if(Thread.holdsLock(this))throw new IllegalStateException("Publication lock order");
        if(!mayWrite)return underMarketAdmission(action);
        long waiting=System.nanoTime();
        synchronized(store){publicationStoreWait.add(System.nanoTime()-waiting);return underMarketAdmission(action);}
    }
    private <T> T underMarketAdmission(java.util.function.Supplier<T> action){
        long waiting=System.nanoTime();
        synchronized(this){long entered=System.nanoTime();publicationMarketWait.add(entered-waiting);try{return action.get();}finally{publicationMarketHold.add(System.nanoTime()-entered);}}
    }
    private void computeScalp(){
        final String id,peer;final long end,generation,epoch,rev,now=System.currentTimeMillis();synchronized(this){Feed f=feeds.get(scalpId);if(closed||f==null||f.bars.isEmpty())return;id=scalpId;generation=scalpGeneration;epoch=feedEpoch;rev=revision;end=f.bars.lastKey();peer=researchPeer(f.market);if(end==scalpEnd&&(now-scalpAttempt<60000||scalpPublished==end+MIN))return;scalpEnd=end;scalpAttempt=now;}
        evaluationAudit.begin(EvaluationAudit.Family.CSCALP);EvaluationAudit.Exit exit=EvaluationAudit.Exit.DISCARDED_BEFORE_DECISION;
        try{
        final long conflicts=store.conflictRevision();
        DecisionHistory history=DecisionHistory.scalp(now,id,peer,(market,start,stop)->{
            synchronized(store){
                if(closed||Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                return store.lifecycleRows(market,start,stop);
            }
        });
        if(closed||Thread.currentThread().isInterrupted())return;
        NavigableMap<Long,Bar> own=history.bars.get(id),related=history.bars.get(peer);
        ScalpStudy.Result result=supervisor.run(StageMonitor.Task.SCALP,
            ()->ScalpStudy.compute(own,related,now,history.scalpGate(id,peer)));
        final List<FlowResearch.Observation> flowRows;final List<ResearchExperience.Row> experienceRows;final String score;
        synchronized(store){if(closed||Thread.currentThread().isInterrupted())return;flowRows=store.flowResearch(id);experienceRows=store.scalpExperience(id);score=store.scalpScore(id);}
        FlowResearch.Result micro=supervisor.run(StageMonitor.Task.MICRO,()->FlowResearch.compute(flowRows,own,now));
        List<ResearchExperience.Evidence> experience=supervisor.run(StageMonitor.Task.EXPERIENCE,()->ResearchExperience.summarize(experienceRows,now));
        LeadLagStudy.Result lag=supervisor.run(StageMonitor.Task.LAG,()->LeadLagStudy.compute(own,related,now));
        ResearchGraph graph=supervisor.run(StageMonitor.Task.GRAPH,()->ResearchGraph.build(id,peer,now,result,micro,lag,experience==null?Collections.emptyList():experience));
        ModelInputIdentity input=captureIdentity(Collections.emptyMap(),history.bars,now);
        List<ModelAttemptJournal.Event> observed=new ArrayList<>();
        boolean mayWrite=result!=null&&result.passed&&result.historicalPathPassed()&&input!=null&&result.membership()!=null;
        boolean admitted=publicationAdmission(mayWrite,()->{
            if(closed||Thread.currentThread().isInterrupted()||scenarioFinalized||generation!=scalpGeneration||epoch!=feedEpoch||rev!=revision||conflicts!=store.conflictRevision()||ingressGaps.get()!=0||!id.equals(scalpId)){scalpAttempt=0;return false;}
            Feed f=feeds.get(id);if(f==null||f.bars.isEmpty()||f.bars.lastKey()!=end)return false;
            long at=System.currentTimeMillis();
            if(scalpResult!=null&&(result==null||scalpResult.origin!=result.origin))endScenario("ORIGIN_REPLACED",at);
            scalpPublished=-1;String reason;
            if(result==null)reason="CALCULATION_NO_RESULT";
            else if(result.origin!=end+MIN)reason="ORIGIN_CHANGED";
            else if(!result.passed)reason=result.state;
            else if(!result.historicalPathPassed())reason="HORIZON_SCREEN_NOT_PASSED";
            else if(f.instrument.view().blocksResearch(at))reason="INSTRUMENT_BLOCKED";
            else if(freshQuote(f,at)==null)reason="QUOTE_UNAVAILABLE";
            else if(latchScenario(f,result,at,freshQuote(f,at))!=ScenarioGuard.State.CURRENT)reason="SCENARIO_NOT_CURRENT";
            else if(input==null||result.membership()==null)reason="PROVENANCE_UNAVAILABLE";
            else if(mayWrite&&store.scalpForecastWithEvidence(id,result,at,now,input)){scalpPublished=result.origin;reason="PUBLISHED";}
            else reason="JOURNAL_REJECTED";
            addAttempt(observed,"CSCALP",id,reason,result==null?"cscalp-unknown":result.peer?"cscalp-knn-v1-peer":"cscalp-knn-v1-own",now,result==null?end+MIN:result.origin,at,result==null?0:result.train,result==null?0:result.test,result==null?0:result.anchor,result==null?null:result.low,result==null?null:result.median,result==null?null:result.high,result==null?null:result.membership());
            enqueueScenario(id,result==null?end+MIN:result.origin,at,"ATTEMPT",reason,scalpPublished==end+MIN,freshQuote(f,at),result==null||result.horizonScores().isEmpty()?null:result.horizonReport());
            scalpResult=result;microResult=micro;scalpScore=score;if(experience!=null)experienceReport=ResearchExperience.report(experience);hypothesisReport=LeadLagStudy.report(lag,peer);graphReport=graph==null?"Граф: ошибка расчёта":graph.report();researchGraph=graph;return true;});
        if(!admitted)return;
        persistAttempts(observed,input);exit=EvaluationAudit.Exit.DECISION_STAGE_FINISHED;
        if(graph!=null){String archive=supervisor.run(StageMonitor.Task.LEDGER,()->{synchronized(ledger){if(closed||Thread.currentThread().isInterrupted())return null;try{ledger.record(id,graph,System.currentTimeMillis());return ledger.report(id);}catch(org.json.JSONException ex){throw new IllegalStateException("Evidence encoding",ex);}}});
            synchronized(this){if(!closed&&generation==scalpGeneration&&id.equals(scalpId)&&archive!=null)ledgerReport=archive;}}
        changed();
        }catch(java.util.concurrent.CancellationException ex){exit=EvaluationAudit.Exit.INTERRUPTED;}
        catch(RuntimeException|Error ex){exit=EvaluationAudit.Exit.FAILED;throw ex;}finally{evaluationAudit.end(EvaluationAudit.Family.CSCALP,exit==EvaluationAudit.Exit.DISCARDED_BEFORE_DECISION&&Thread.currentThread().isInterrupted()?EvaluationAudit.Exit.INTERRUPTED:exit);}
    }
    /** Read-only bounded archive query; do not hold engine monitor during disk I/O. */
    public org.json.JSONObject archivedMarkets(String after,int limit)throws org.json.JSONException{
        synchronized(store){if(closed)throw new IllegalStateException("Engine stopped");return store.archivedMarkets(after,limit);}
    }
    public ReplayWindow replayWindow(String id,long decision,int minutes){
        final boolean active;
        synchronized(this){if(closed)throw new IllegalStateException("Engine stopped");active=feeds.containsKey(id);}
        synchronized(store){if(closed)throw new IllegalStateException("Engine stopped");if(!active&&!store.hasArchivedMarket(id))throw new IllegalArgumentException("Unknown market");return store.replayWindow(id,decision,minutes);}
    }
    public org.json.JSONObject historyPage(String id,String model,int h,int days,String build,long before,long asOf)throws org.json.JSONException{
        synchronized(store){if(closed)throw new IllegalStateException("Engine stopped");return store.historyPage(id,model,h,days,build,before,asOf);}
    }
    public org.json.JSONObject attemptHistory(String id,String family,int days,String build,String filter,long asOf)throws org.json.JSONException{
        synchronized(modelAttempts){if(closed)throw new IllegalStateException("Engine stopped");return modelAttempts.statusHistory(id,family,days,build,filter,asOf);}
    }
    public org.json.JSONObject archiveRows(String id,String table,long before,int afterH,int limit)throws org.json.JSONException{
        final boolean active;
        synchronized(this){if(closed)throw new IllegalStateException("Engine stopped");active=feeds.containsKey(id);}
        synchronized(store){if(closed)throw new IllegalStateException("Engine stopped");if(!active&&!store.hasArchivedMarket(id))throw new IllegalArgumentException("Unknown market");return store.archiveRows(id,table,before,afterH,limit);}
    }
    public synchronized ResearchGraph researchGraph(String id){return !closed&&scalpId.equals(id)?researchGraph:null;}
    public void listen(Runnable r){listener=r==null||closed?()->{}:r;if(closed)listener=()->{};}
    private void changed(){Runnable r;synchronized(this){r=listener;}r.run();}
    public boolean add(Market m){
        synchronized(barCommitLock){
            synchronized(this){if(closed||feeds.containsKey(m.id)||feeds.size()>=32)return false;}
            NavigableMap<Long,Bar> history;Feed restored;
            synchronized(store){
                if(closed)return false;history=store.load(m.id);restored=new Feed(m,history);
                if(!history.isEmpty())restored.disputed.addAll(store.conflictTimes(m.id,history.firstKey(),history.lastKey()));
            }
            synchronized(this){if(closed||feeds.containsKey(m.id)||feeds.size()>=32)return false;feeds.put(m.id,restored);feedEpoch++;revision++;return true;}
        }
    }
    public synchronized List<Market> expireDated(long now){List<Market> removed=new ArrayList<>();Iterator<Map.Entry<String,Feed>> it=feeds.entrySet().iterator();while(it.hasNext()){Map.Entry<String,Feed> x=it.next();Market m=x.getValue().market;if(m.deliveryAt>0&&now>=m.deliveryAt){removed.add(m);it.remove();btcLinks.remove(m.id);structures.remove(m.id);forecasts.remove(m.id);correlations.remove(m.id);studies.remove(m.id);activities.remove(m.id);frames.remove(m.id);retests.remove(m.id);scores.remove(m.id);published.remove(m.id);if(scalpId.equals(m.id)){endScenario("INSTRUMENT_EXPIRED",now);scalpGeneration++;endedOrigin=-1;scalpId="";scalpResult=null;microResult=null;scalpPublished=-1;scalpScore="0 оценённых прогнозов CScalp";experienceReport="Опыт: ожидание данных";hypothesisReport="Гипотеза: ожидание данных";graphReport="Граф: ожидание данных";researchGraph=null;ledgerReport="Архив: ожидание";}}}if(!removed.isEmpty()){feedEpoch++;flowGraph.clear();flowAt=0;correlations.clear();revision++;changed();}return removed;}
    private static Quote latestQuote(Feed f){return f.top!=null&&(f.quote==null||f.top.event>f.quote.event)?f.top:f.quote;}
    private Quote freshQuote(Feed f,long now){if(ingressBlocked(f))return null;return Quote.prefer(f.quote,f.top,now,SystemClock.elapsedRealtime());}
    private ScenarioGuard.State assessScalp(Feed f,ScalpStudy.Result r,long now,Quote q){
        if(r==null||!r.available())return ScenarioGuard.State.WAITING;
        return ScenarioGuard.assess(r.origin,now,r.anchor,r.low,r.median,r.high,q,!f.instrument.view().blocksResearch(now)&&!f.bars.isEmpty()&&now>=f.bars.lastKey()+MIN&&now-f.bars.lastKey()-MIN<=120000);
    }
    // Called with Engine monitor. Queue bounded; no DB writes in quote or View path.
    private void enqueueScenario(String id,long origin,long at,String kind,String reason,boolean journaled,Quote q){enqueueScenario(id,origin,at,kind,reason,journaled,q,null);}
    private void enqueueScenario(String id,long origin,long at,String kind,String reason,boolean journaled,Quote q,String horizonEvidence){
        if(scenarioFinalized||id==null||id.isEmpty()||origin<0||at<=0)return;
        long seq=++scenarioSequence;
        if(scenarioPending.size()>=256){scenarioDropped++;return;}
        try{scenarioPending.addLast(new ScenarioEventJournal.Event(scenarioSession,seq,id,scalpGeneration,origin,at,kind,reason,journaled,q==null?Double.NaN:q.bid,q==null?Double.NaN:q.ask,horizonEvidence));}
        catch(IllegalArgumentException ex){scenarioDropped++;scenarioEventStatus="Scenario events: invalid event rejected";}
    }
    private void endScenario(String reason,long at){
        if(scalpResult!=null&&scalpResult.available()&&endedOrigin!=scalpResult.origin){
            endedOrigin=scalpResult.origin;enqueueScenario(scalpId,endedOrigin,at,"DISPLAY_ENDED",reason,scalpPublished==endedOrigin,null);
        }
    }
    private ScenarioGuard.State latchScenario(Feed f,ScalpStudy.Result r,long at,Quote q){
        ScenarioGuard.State observed=assessScalp(f,r,at,q);
        if(r==null||!r.available())return observed;
        ScenarioGuard.State before=f.scalpInvalidation.apply(r.origin,ScenarioGuard.State.CURRENT);
        ScenarioGuard.State state=f.scalpInvalidation.apply(r.origin,observed);
        if(before==ScenarioGuard.State.CURRENT&&state==ScenarioGuard.State.CONFLICT)
            enqueueScenario(f.market.id,r.origin,at,"INVALIDATED","QUOTE_CONFLICT",scalpPublished==r.origin,q);
        return state;
    }
    private void finishScenarioEvents(){
        synchronized(this){if(!scenarioFinalized){endScenario("ENGINE_STOPPED",System.currentTimeMillis());scenarioFinalized=true;}}
        flushScenarioEvents();flushScenarioEvents();
    }
    private void flushScenarioEvents(){
        synchronized(scenarioFlushLock){
            List<ScenarioEventJournal.Event> rows=new ArrayList<>();
            synchronized(this){for(ScenarioEventJournal.Event event:scenarioPending){rows.add(event);if(rows.size()==ScenarioEventJournal.BATCH)break;}}
            if(rows.isEmpty())return;
            try{
                scenarioEvents.append(rows);
                synchronized(this){for(ScenarioEventJournal.Event event:rows){if(scenarioPending.peekFirst()!=event)throw new IllegalStateException("Scenario queue order");scenarioPending.removeFirst();}scenarioRecorded+=rows.size();}
                scenarioEventStatus="Scenario events: saved";
            }catch(RuntimeException ex){scenarioEventStatus="Scenario events: "+ex.getClass().getSimpleName()+"; pending retained";}
        }
    }
    private void observeQuote(Feed f,Quote applied){
        long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        Quote q=freshQuote(f,now);f.live.quote(q,now,elapsed);
        if(applied==q&&!ingressBlocked(f)&&f.instrument.view().confirmed(now,elapsed))
            f.targetQuotes.offer(applied,now,elapsed);
        if(f.market.id.equals(scalpId)&&scalpResult!=null)latchScenario(f,scalpResult,now,q);
    }
    private void invalidateSelected(Feed f){
        f.autoGeneration++;f.targetQuotes.clear();f.autoFrame=null;f.flowContext=null;f.impacts.clear();
        if(!f.bars.isEmpty()){
            long origin=f.bars.lastKey()+MIN;boolean first=f.scalpInvalidation.apply(origin,ScenarioGuard.State.CURRENT)==ScenarioGuard.State.CURRENT;
            f.scalpInvalidation.invalidate(origin,ScenarioGuard.State.SESSION_RESET);
            if(first&&f.market.id.equals(scalpId))enqueueScenario(f.market.id,origin,System.currentTimeMillis(),"INVALIDATED","SESSION_RESET",scalpPublished==origin,null);
        }
    }
    public synchronized long quoteAge(String id,long now){Feed f=feeds.get(id);if(f==null)return Long.MAX_VALUE;long elapsed=SystemClock.elapsedRealtime();return Math.min(f.quote==null?Long.MAX_VALUE:f.quote.age(now,elapsed),f.top==null?Long.MAX_VALUE:f.top.age(now,elapsed));}
    public synchronized long quoteAge(String id,int depth,long now,long elapsed){Feed f=feeds.get(id);Quote q=f==null?null:depth==1?f.top:f.quote;return q==null?Long.MAX_VALUE:q.age(now,elapsed);}
    public synchronized void resetBook(String id){Feed f=feeds.get(id);if(f!=null){invalidateSelected(f);f.live.resetQuotes();f.quote=f.top=null;f.book.reset();f.topBook.reset();if(chartTape.selected(id))chartTape.resetDepth();f.error="Обновление подписки стакана";changed();}}
    public synchronized void resetBook(String id,int depth){Feed f=feeds.get(id);if(f!=null){invalidateSelected(f);f.live.resetQuotes();if(depth==1){f.top=null;f.topBook.resetForRepair();}else if(depth==50){f.quote=null;f.book.resetForRepair();if(chartTape.selected(id))chartTape.resetDepth();}else throw new IllegalArgumentException("depth");f.error="Обновление подписки L"+depth;changed();}}
    public synchronized Outcome topBook(String id,long u,long seq,long published,long matching,long now,long elapsed,double[][] b,double[][] a){Feed f=feeds.get(id);if(closed||f==null)return Outcome.IGNORED;
        try{Quote q=f.topBook.apply(u,seq,published,matching,now,elapsed,b,a);if(q==null)return Outcome.IGNORED;f.top=q;if(q.fresh(System.currentTimeMillis(),SystemClock.elapsedRealtime()))f.error="";observeQuote(f,q);changed();return Outcome.APPLIED;}
        catch(IllegalArgumentException ex){invalidateSelected(f);f.live.resetQuotes();f.top=null;f.error="Некорректный L1: "+ex.getMessage();changed();return Outcome.REJECTED;}}
    public String sessionId(){return scenarioSession;}
    public synchronized List<Market> markets(){List<Market> list=new ArrayList<>();for(Feed f:feeds.values())list.add(f.market);return list;}
    public synchronized List<String> targets(){List<String> r=new ArrayList<>();for(Feed f:feeds.values())if(f.market.target)r.add(f.market.id);return r;}
    public synchronized void wsNotice(String category,String notice){if(!closed&&("spot".equals(category)||"linear".equals(category))){wsNotices.put(category,notice);wsNoticeCounts.merge(category,1L,Long::sum);}}
    public synchronized void discovery(String s){discovery=s;changed();}
    public synchronized String discovery(){return discovery;}
    public synchronized String computeError(){return computeError;}
    public synchronized void connection(String category,String reason){
        if(closed)return;feedEpoch++;flowGraph.clear();flowAt=0;
        Feed selectedRegime=feeds.get(regimeId);if(selectedRegime!=null&&selectedRegime.market.category.equals(category)){regimeGeneration++;regimeCurrent=null;regimeStatus="Разрыв соединения; новое подтверждение обязательно";}
        for(Feed affected:feeds.values())if(affected.market.category.equals(category)||researchPeer(affected.market).startsWith(category+":"))invalidateSelected(affected);
        for(Feed f:feeds.values())if(f.market.category.equals(category)){if(chartTape.selected(f.market.id))chartTape.reset();f.live.reset();f.tradeEvent=0;f.quote=f.top=null;f.forming=null;f.book.reset();f.topBook.reset();f.profile.reset();long resetAt=System.currentTimeMillis();f.flowCoverage.advance(resetAt,f.flow,f.bars,ingressBlocked(f));f.saveChartFlow(resetAt);f.flow.reset(resetAt);f.chartSeries.interrupt(resetAt);f.formingMatched=0;f.liquidations.reset();f.derivatives.reset();f.telemetry.disconnected();f.error=reason;f.ack=reason;f.liqAck=reason;}ingressGaps.getAndUpdate(x->x&~categoryBit(category));changed();
    }
    public synchronized InstrumentRegistry.View instrument(String id){Feed f=feeds.get(id);return f==null?null:f.instrument.view();}
    public synchronized void instrumentResult(String id,InstrumentRegistry.Spec spec,InstrumentRegistry.Fetch result,long utc){
        Feed f=feeds.get(id);if(closed||f==null)return;
        if(spec!=null&&!id.equals(spec.id()))throw new IllegalArgumentException("Instrument identity mismatch");
        f.instrument.update(spec,result,utc);changed();
    }
    public synchronized void subscriptionRequested(String id,List<FeedTelemetry.Topic> topics,long elapsed){Feed f=feeds.get(id);if(!closed&&f!=null)for(FeedTelemetry.Topic t:topics)f.telemetry.request(t,elapsed);}
    public synchronized void subscriptionResult(String id,List<FeedTelemetry.Topic> topics,FeedTelemetry.Ack result,long elapsed){Feed f=feeds.get(id);if(!closed&&f!=null)for(FeedTelemetry.Topic t:topics)f.telemetry.ack(t,result,elapsed);}
    public synchronized void feedMessage(String id,FeedTelemetry.Topic topic,long published,long received,long elapsed,long finished,FeedTelemetry.Batch batch){Feed f=feeds.get(id);if(!closed&&f!=null)f.telemetry.message(topic,published,received,elapsed,finished,batch);}
    public synchronized void ack(String id,String state){Feed f=feeds.get(id);if(f!=null){f.ack=state;changed();}}
    public synchronized void error(String id,String state){Feed f=feeds.get(id);if(f!=null){f.error=state;changed();}}
    public synchronized void rest(String id,String state){Feed f=feeds.get(id);if(f!=null){f.rest=state;changed();}}
    public synchronized Outcome book(String id,boolean snapshot,long u,long seq,long published,long matching,long now,long elapsed,double[][] b,double[][] a){
        Feed f=feeds.get(id);if(closed||f==null)return Outcome.IGNORED;
        try{Quote q=f.book.apply(snapshot,u,seq,published,matching,now,elapsed,b,a);if(q==null)return Outcome.IGNORED;f.quote=q;f.error=q.fresh(System.currentTimeMillis(),SystemClock.elapsedRealtime())?"":"Устаревшая котировка L50";if(!ingressBlocked(f)&&chartTape.wantsDepth(id,now))chartTape.book(id,f.book.levels(now,elapsed),now);observeQuote(f,q);changed();return Outcome.APPLIED;}
        catch(IllegalArgumentException ex){invalidateSelected(f);f.live.resetQuotes();f.quote=null;if(chartTape.selected(id))chartTape.resetDepth();f.error="Некорректный стакан: "+ex.getMessage();changed();return Outcome.REJECTED;}
    }
    /** Only actual Bybit public trades. No quote midpoint or candle-close substitution. */
    public synchronized VenueMatrix.Print latestBybitTrade(String id,long now,long elapsed){
        Feed f=feeds.get(id);
        if(closed||f==null||f.tradeEvent==0||ingressBlocked(f)||f.flow.tradesUncertain(now))return null;
        InstrumentRegistry.View instrument=f.instrument.view();
        if(!instrument.confirmed(now,elapsed))return null;
        InstrumentRegistry.Spec spec=instrument.spec;
        boolean linear="linear".equals(f.market.category);
        if(!"USDT".equals(spec.quote)||!f.market.symbol.equals(spec.base+spec.quote)
            ||!(linear?"LinearPerpetual":"Spot").equals(spec.contract)
            ||linear&&!"USDT".equals(spec.settle))return null;
        return new VenueMatrix.Print(f.tradePrice,f.tradeEvent,f.tradeReceived,f.tradeElapsed);
    }
    public synchronized Outcome trades(String id,long t,double price,double size,boolean buy,String tradeId,boolean block,long now){Feed f=feeds.get(id);if(closed||f==null)return Outcome.IGNORED;if(!f.flow.add(t,price,size,buy,tradeId,block,now))return Outcome.IGNORED;if(!block){
            if(!ingressBlocked(f)&&t>=f.tradeEvent&&t<=now+1000&&now-t<=5000){
                f.tradeEvent=t;f.tradeReceived=now;f.tradePrice=price;
                f.tradeElapsed=SystemClock.elapsedRealtime();
            }
            if(!ingressBlocked(f)&&chartTape.selected(id)){InstrumentRegistry.View meta=f.instrument.view();if(meta.fetch==InstrumentRegistry.Fetch.FOUND&&meta.spec!=null&&meta.spec.trading(now)&&meta.spec.fresh(now,SystemClock.elapsedRealtime()))chartTape.trade(id,t,price,size,buy,meta.spec.tick,now);}f.profile.add(t,price,size,buy,tradeId,now);f.chartSeries.trade(t,price,size,buy,now);if(!ingressBlocked(f))f.live.trade(t,price,size,buy,System.currentTimeMillis(),SystemClock.elapsedRealtime());}changed();return Outcome.APPLIED;}
    public synchronized Outcome liquidation(String id,long t,String side,double size,double price,long now){Feed f=feeds.get(id);return !closed&&f!=null&&f.market.category.equals("linear")&&f.liquidations.add(t,side,size,price,now)?Outcome.APPLIED:Outcome.IGNORED;}
    public synchronized void liquidationReady(String id,long now){Feed f=feeds.get(id);if(!closed&&f!=null){f.liquidations.ready(now);f.liqAck="Подписка подтверждена";}}
    public synchronized void liquidationStatus(String id,String status){Feed f=feeds.get(id);if(!closed&&f!=null)f.liqAck=status;}
    public synchronized void liquidationError(String id,String error){Feed f=feeds.get(id);if(!closed&&f!=null){f.liquidations.reset();f.liqAck=error;}}
    public synchronized HistoryPlan historyGap(String id,long now){
        Feed f=feeds.get(id);if(closed||f==null)return null;
        InstrumentRegistry.View meta=f.instrument.view();
        if(meta.spec==null||meta.fetch!=InstrumentRegistry.Fetch.FOUND||!meta.spec.fresh(now,SystemClock.elapsedRealtime())||!meta.spec.trading(now))return null;
        return HistoryGap.latest(f.bars,now,meta.spec.launch,meta.spec.delivery);
    }
    public synchronized int contiguousCount(String id){Feed f=feeds.get(id);return f==null?0:Structure.tail(f.bars,CAP).size();}
    public synchronized Outcome ticker(String id,boolean snapshot,long published,long received,long sequence,Double mark,Double index,Double funding,Double oi){
        Feed f=feeds.get(id);if(closed||f==null||!"linear".equals(f.market.category))return Outcome.IGNORED;
        return f.derivatives.accept(snapshot,published,received,sequence,mark,index,funding,oi)?Outcome.APPLIED:Outcome.IGNORED;
    }
    public Outcome candle(String id,Bar b,boolean confirmed,long now,long published){
        return candle(id,b,confirmed,now,published,published);
    }
    public Outcome candle(String id,Bar b,boolean confirmed,long now,long published,long matched){
        if(!confirmed){
            synchronized(this){
                Feed f=feeds.get(id);if(closed||f==null)return Outcome.IGNORED;
                if(b.t<=now&&b.t+MIN>now&&(f.bars.isEmpty()||b.t>f.bars.lastKey())){
                    long stamp=matched>=b.t&&matched<b.t+MIN&&matched<=now+2000?matched:Math.min(now,b.t+MIN-1);
                    if(f.forming!=null&&f.forming.t==b.t&&stamp<f.formingMatched)return Outcome.IGNORED;
                    f.forming=b;f.formingMatched=stamp;changed();return Outcome.APPLIED;
                }
                return Outcome.IGNORED;
            }
        }
        if(b.t+MIN>now)return Outcome.IGNORED;
        long queued=System.nanoTime();
        synchronized(barCommitLock){
            barWriterWait.add(System.nanoTime()-queued);
            final Feed target;synchronized(this){target=feeds.get(id);if(closed||target==null)return Outcome.IGNORED;}
            Store.WriteResult saved=commitBars(id,Collections.singletonList(b),Store.BarSource.WS_CONFIRMED,now,published);
            if(saved==null)return Outcome.IGNORED;
            long publish=System.nanoTime();
            synchronized(this){
                barPublishWait.add(System.nanoTime()-publish);
                if(closed||feeds.get(id)!=target)return Outcome.IGNORED;
                mergeBars(target,saved);if(target.forming!=null&&target.forming.t<=b.t)target.forming=null;changed();
                return saved.conflicts>0?Outcome.REJECTED:saved.inserted>0?Outcome.APPLIED:Outcome.IGNORED;
            }
        }
    }
    public void backfill(String id,List<Bar> bars,long received,long published){
        long queued=System.nanoTime();
        synchronized(barCommitLock){
            barWriterWait.add(System.nanoTime()-queued);
            final Feed target;synchronized(this){target=feeds.get(id);if(closed||target==null)return;}
            Store.WriteResult saved=commitBars(id,bars,Store.BarSource.REST_HISTORY,received,published);if(saved==null)return;
            long publish=System.nanoTime();
            synchronized(this){barPublishWait.add(System.nanoTime()-publish);if(closed||feeds.get(id)!=target)return;
                mergeBars(target,saved);if(target.forming!=null&&!target.bars.isEmpty()&&target.forming.t<=target.bars.lastKey())target.forming=null;
                target.rest="REST: "+saved.inserted+" новых · конфликтов "+saved.conflicts;changed();
            }
        }
    }
    private Store.WriteResult commitBars(String id,Collection<Bar> bars,Store.BarSource source,long received,long published){
        long start=System.nanoTime();
        try{synchronized(store){if(closed)return null;return store.writeObserved(id,bars,source,received,published);}}
        finally{writeLatency.add(System.nanoTime()-start);}
    }
    /** Engine monitor only. Merge the canonical committed rows, not the incoming candidate. */
    private void mergeBars(Feed f,Store.WriteResult saved){
        boolean modified=false;
        for(Bar b:saved.canonical.values())if(!f.bars.containsKey(b.t)){f.bars.put(b.t,b);modified=true;}
        if(f.disputed.addAll(saved.conflicting))f.minuteAudit.invalidate();
        while(f.bars.size()>CAP)f.bars.pollFirstEntry();
        if(!f.bars.isEmpty())f.disputed.headSet(f.bars.firstKey(),false).clear();
        if(modified||saved.conflicts>0){revision++;f.projected=null;f.historyRevision++;}
    }
    public static final class QuoteObservation{
        public final Market market;public final Quote quote;public final long captured;public final double lastClose;public final long lastCloseAt;
        QuoteObservation(Market m,Quote q,long at,Bar bar){market=m;quote=q;captured=at;lastClose=bar==null?Double.NaN:bar.c;lastCloseAt=bar==null?0:bar.t+MIN;}
    }
    public synchronized List<QuoteObservation> observeQuotes(String first,String second){
        if(closed)throw new IllegalStateException("Engine stopped");long now=System.currentTimeMillis();List<QuoteObservation> out=new ArrayList<>();
        for(String id:second==null?new String[]{first}:new String[]{first,second}){Feed f=feeds.get(id);if(f==null)throw new IllegalArgumentException("Unknown active market");out.add(new QuoteObservation(f.market,freshQuote(f,now),now,f.bars.isEmpty()?null:f.bars.lastEntry().getValue()));}return Collections.unmodifiableList(out);
    }
    public synchronized Market.Quote quote(String id,long now){Feed f=feeds.get(id);return f==null?null:freshQuote(f,now);}
    /** Explicit bounded diagnostic request. Capture live inputs under one short engine lock,
     * then read strict closed-bar lineage and compute outside the engine monitor. */
    public FeatureFrame features(String id){
        if(!featureBusy.compareAndSet(false,true))throw new IllegalStateException("Feature computation already running");
        try{
            final long now,elapsed,epoch;final Market selected;final Quote l1,l50;final Book.Depth depth;final Book.Flow ofi;
            final List<OrderFlow.Candle> flow;final int thresholdN;final double threshold;final VolumeProfile.Result profile;final DerivativeState.Snapshot derivatives;final Liquidations.Result liq;
            Map<String,CrossFeatures.Live> live=new TreeMap<>();
            synchronized(this){
                Feed f=feeds.get(id);if(closed||f==null)throw new IllegalArgumentException("Unknown active market");
                now=System.currentTimeMillis();elapsed=SystemClock.elapsedRealtime();epoch=feedEpoch;selected=f.market;l1=f.top;l50=f.quote;
                depth=f.book.depth(now,elapsed);ofi=f.book.flow(now,elapsed);flow=f.flow.snapshot(now,f.bars);thresholdN=f.flow.thresholdSamples();threshold=f.flow.threshold();profile=f.profile.result(now);derivatives=f.derivatives.snapshot(now);liq=f.liquidations.result(now);
                for(Feed x:feeds.values())live.put(x.market.id,new CrossFeatures.Live(x.market,Quote.prefer(x.quote,x.top,now,elapsed),x.instrument.view()));
            }
            Map<String,ReplayWindow> input=new TreeMap<>();
            synchronized(store){
                if(closed)throw new IllegalStateException("Engine stopped");
                for(String m:live.keySet()){
                    if(Thread.currentThread().isInterrupted())throw new IllegalStateException("Feature computation interrupted");
                    input.put(m,store.replayWindow(m,now,m.equals(id)?2880:241));
                }
            }
            ReplayWindow own=input.get(id);FeatureFrame bars=sharedFeatures.bars(own);
            FeatureFrame.Builder out=new FeatureFrame.Builder(id,"LIVE_OBSERVED_WITH_STRICT_M1",now,CrossFeatures.inputHash(input));
            out.copy(bars);for(Map.Entry<String,ReplayWindow> x:input.entrySet())out.sourceHash(x.getKey(),x.getValue().inputSha256);
            MicroFeatures.add(out,selected,now,elapsed,l1,l50,depth,ofi,flow,thresholdN,threshold,profile,derivatives,liq,own.eligible());
            CrossFeatures.add(out,selected,input,live,now,elapsed);
            FeatureFrame result=out.finish();
            synchronized(this){if(closed||epoch!=feedEpoch||ingressGaps.get()!=0||!feeds.containsKey(id))throw new IllegalStateException("Market session changed during feature computation");}
            return result;
        }finally{featureBusy.set(false);}
    }
    private LiveCrossContext.Snapshot crossObserved(Feed selected,long now,long elapsed){
        Map<String,LiveCrossContext.Input> input=new LinkedHashMap<>();
        for(Feed f:feeds.values())input.put(f.market.id,new LiveCrossContext.Input(f.market,freshQuote(f,now),f.instrument.view(),LiveCrossContext.return3(f.bars,f.disputed,now),ingressBlocked(f)));
        return LiveCrossContext.capture(selected.market,input,now,elapsed);
    }
    public synchronized View view(String id,long now){return view(id,now,60);}
    public synchronized View view(String id,long now,int interval){
        Feed f=feeds.get(id);if(closed||f==null)return null;Forecast.Result fc=forecasts.get(id);
        if(fc!=null&&fc.available()&&(f.instrument.view().blocksResearch(now)||!Objects.equals(published.get(id),fc.origin)||now>=fc.origin+Forecast.H*MIN||freshQuote(f,now)==null||f.bars.isEmpty()||now-f.bars.lastKey()-MIN>120000))fc=fc.withheld("NOT_CURRENT_OR_NOT_JOURNALED");
        Quote visibleQuote=freshQuote(f,now);
        ScalpStudy.Result sr=id.equals(scalpId)&&scalpResult!=null&&!f.bars.isEmpty()&&scalpResult.origin==f.bars.lastKey()+MIN?scalpResult:null;
        ScenarioGuard.State scenario=latchScenario(f,sr,now,visibleQuote);
        if(id.equals(scalpId)&&scalpResult!=null&&now>=scalpResult.origin+MIN)endScenario("DISPLAY_WINDOW_EXPIRED",now);
        LiveMarketState.Snapshot observed=f.live.snapshot(visibleQuote,now,SystemClock.elapsedRealtime(),ingressBlocked(f)||f.flow.tradesUncertain(now));
        long started=System.nanoTime();try{
            LiveCrossContext.Snapshot cross=crossObserved(f,now,SystemClock.elapsedRealtime());
            return new View(f,now,structures.get(id),fc,correlations.getOrDefault(id,Collections.emptyMap()),scores.getOrDefault(id,"Ожидание"),studies.get(id),activities.get(id),frames.getOrDefault(id,Collections.emptyList()),retests.get(id),flowGraph.getOrDefault(id,Collections.emptyMap()),flowAt,interval,sr,id.equals(scalpId)?microResult:null,cross.breadth,id.equals(scalpId)&&scalpResult!=null&&scalpPublished==scalpResult.origin&&now>=scalpPublished&&now<scalpPublished+ScalpStudy.H*MIN&&!f.instrument.view().blocksResearch(now)&&freshQuote(f,now)!=null,id.equals(scalpId)?scalpScore:"",id.equals(regimeId)?regimeCurrent:null,id.equals(regimeId)?regimeMarkers:Collections.emptyList(),id.equals(regimeId)?regimeStatus:"Рынок не наблюдается",visibleQuote,scenario,observed,cross,chartTape.snapshot(id,now),f.autoFrame,btcLinks.get(id),storagePaused?"Мало места. Для продолжения нужно 320 МиБ свободного места.":resourcePaused?"Устройство перегружено. Расчёты продолжатся автоматически.":f.flow.tradesUncertain(now)?"Проверяем поток сделок после пропуска.":"",computed==revision?lastComputedAt:0);}finally{viewBuild.add(System.nanoTime()-started);}
    }
    public synchronized String overview(long now){
        int q=0,b=0;for(Feed f:feeds.values()){if(freshQuote(f,now)!=null)q++;if(!f.bars.isEmpty()&&now-f.bars.lastKey()-MIN<=120000&&now>=f.bars.lastKey()+MIN)b++;}
        return "Свежие котировки "+q+"/"+feeds.size()+" · закрытые свечи "+b+"/"+feeds.size()+"\n"+discovery+"\nЦиклы расчёта "+computeCount+" · последний "+computeMs+" мс"+(computeError.isEmpty()?"":"\nВычисления: "+computeError);
    }
    /** Diagnostic snapshot only. Session counters are not a complete exchange packet denominator. */
    /** File ordering lock is distinct from the Engine monitor. A stopped snapshot cannot be
     * overwritten by a queued running checkpoint. No disk writes under Engine monitor. */
    public boolean persistMarketQuality(String state)throws Exception{
        if(!"INCOMPLETE_SESSION".equals(state)&&!"RUNNING_CHECKPOINT".equals(state)&&!"STOPPED_SNAPSHOT".equals(state))throw new IllegalArgumentException("Quality state");
        if(qualityContext==null)return false;
        synchronized(qualityFileLock){
            if(qualityFinalized||closed)return false;
            long elapsed=SystemClock.elapsedRealtime();
            if("INCOMPLETE_SESSION".equals(state)&&lastQualityElapsed>=0)return false;
            if("RUNNING_CHECKPOINT".equals(state)&&lastQualityElapsed>=0&&elapsed-lastQualityElapsed<60000)return false;
            // Keep finalization sticky even if disk write fails; older snapshots remain explicitly incomplete.
            if("STOPPED_SNAPSHOT".equals(state)){qualityFinalized=true;finishScenarioEvents();}
            try{
                org.json.JSONObject report=marketQuality(System.currentTimeMillis(),state);
                com.enaclee.enaverse.data.MarketQualityFile.write(qualityContext,report);
                lastQualityElapsed=elapsed;qualityFileStatus="Quality checkpoint: "+state;return true;
            }catch(Exception e){qualityFileStatus="Quality checkpoint failed: "+e.getClass().getSimpleName();throw e;}
        }
    }
    private void checkpointQuality(){
        if(closed||Thread.currentThread().isInterrupted())return;
        try{persistMarketQuality("RUNNING_CHECKPOINT");}catch(Exception ignored){/* status recorded; retry next live cycle */}
    }
    public synchronized org.json.JSONObject marketQuality(long now,String status)throws org.json.JSONException{
        org.json.JSONArray rows=new org.json.JSONArray();
        for(Feed f:feeds.values()){
            boolean blocked=ingressBlocked(f);
            f.flowCoverage.advance(now,f.flow,f.bars,blocked);
            OrderFlow.Coverage c=f.flow.coverage(now,f.bars);
            org.json.JSONObject sessionCounts=new org.json.JSONObject(),counts=new org.json.JSONObject();
            for(OrderFlow.CoverageState state:OrderFlow.CoverageState.values())sessionCounts.put(state.name(),f.flowCoverage.count(state));
            org.json.JSONObject session=new org.json.JSONObject().put("from_ms",f.flowCoverage.from()).put("through_exclusive_ms",f.flowCoverage.through())
                .put("expected_mature_buckets",f.flowCoverage.expected()).put("unobservable_buckets",f.flowCoverage.unknown()).put("known_ingress_blocked_buckets",f.flowCoverage.blocked())
                .put("clock_regressions",f.flowCoverage.clockRegressions()).put("bucket_status",sessionCounts)
                .put("method","first inspection only; no retrospective improvement; wall-clock UTC intervals, not guaranteed exchange activity");
            org.json.JSONObject topicRows=new org.json.JSONObject();
            for(FeedTelemetry.Observation o:f.telemetry.snapshot(SystemClock.elapsedRealtime())){
                topicRows.put(o.topic.name(),new org.json.JSONObject().put("ack",o.ack.name()).put("messages",o.messages).put("applied",o.applied).put("ignored",o.ignored).put("rejected",o.rejected)
                    .put("malformed_messages",o.malformed).put("processing_failures",o.processingFailures).put("subscription_requests",o.requests).put("refusals",o.refusals).put("timeouts",o.timeouts)
                    .put("send_failures",o.sendFailures).put("message_age_ms",o.messageAgeMs<0?org.json.JSONObject.NULL:o.messageAgeMs)
                    .put("applied_age_ms",o.appliedAgeMs<0?org.json.JSONObject.NULL:o.appliedAgeMs));
            }
            for(OrderFlow.CoverageState state:OrderFlow.CoverageState.values())counts.put(state.name(),c.count(state));
            int bars=0,zero=0;long minute=now/MIN*MIN;
            for(Bar b:f.bars.tailMap(minute-60*MIN,true).values())if(b.t<minute){bars++;if(b.v==0)zero++;}
            Quote q=freshQuote(f,now),last=latestQuote(f);
            long impactClock=SystemClock.elapsedRealtime();
            org.json.JSONObject row=new org.json.JSONObject().put("market",f.market.id)
                .put("instrument",f.instrument.view().json(now,SystemClock.elapsedRealtime()))
                .put("fresh_quote",q!=null).put("last_quote_published_ms",last==null?org.json.JSONObject.NULL:last.publishedAt)
                .put("spread_bps",q==null?org.json.JSONObject.NULL:(q.ask-q.bid)/q.mid()*10000)
                .put("last_closed_bar_ms",f.bars.isEmpty()?org.json.JSONObject.NULL:f.bars.lastKey())
                .put("bars_60m",bars).put("zero_volume_bars_60m",zero)
                .put("flow_from_ms",c.from).put("flow_to_exclusive_ms",c.to).put("flow_expected_mature_buckets",c.expected())
                .put("flow_bucket_status",counts).put("flow_session",session).put("topic_telemetry",topicRows).put("ingress_blocked_at_snapshot",blocked).put("accepted_trade_rows",c.accepted).put("duplicate_trade_rows",c.duplicates)
                .put("invalid_trade_rows",c.invalid).put("too_old_trade_rows",c.tooOld).put("future_trade_rows",c.tooFuture)
                .put("reordered_trade_rows",c.reordered).put("active_id_evictions",c.activeIdEvictions).put("segment_resets",c.resets)
                .put("depth_impact",f.book.impact(now,impactClock,q,!blocked&&DepthImpact.supported(f.instrument.view(),now,impactClock)).json())
                .put("minute_lab",f.minuteAudit.json(f.trainedRevision==f.historyRevision?f.minuteResult:null))
                .put("m1_disputed_cached",f.disputed.size()).put("ambiguous_trade_drops",f.flow.ambiguousDrops())
                .put("trade_window_uncertain",f.flow.tradesUncertain(now)).put("rest_status",f.rest).put("history_archive_status",f.historyProgressStatus)
                .put("flow_context",f.flowContext==null?org.json.JSONObject.NULL:f.flowContext.json())
                .put("autoscalp_generation",f.autoGeneration).put("autoscalp_frame_at",f.autoFrame==null?org.json.JSONObject.NULL:f.autoFrame.at)
                .put("autoscalp_quality",f.autoFrame==null?"NOT_SAMPLED":f.autoFrame.qualityState)
                .put("autoscalp_scope","same 5s desired cadence for all subscribed markets; actual gaps remain explicit");
            HistoryProgress p=f.historyProgress;
            row.put("history_archive",p==null?org.json.JSONObject.NULL:new org.json.JSONObject().put("floor_ms",p.plan.floor).put("end_ms",p.plan.end).put("cursor_ms",p.plan.cursor).put("attempted_minutes",p.plan.attemptedMinutes()).put("total_minutes",p.plan.totalMinutes()).put("stored_slots_when_inspected",p.storedSlots).put("successful_network_pages",p.requests).put("already_complete_pages",p.cachedPages).put("empty_responses",p.emptyResponses));
            rows.put(row);
        }
        return new org.json.JSONObject().put("schema","market-quality-v1").put("source_sha",com.enaclee.enaverse.BuildConfig.SOURCE_SHA)
            .put("minute_runs",minuteRuns).put("minute_rejected",minuteRejected).put("minute_cost",minuteCost.snapshot().json())
            .put("session_started_ms",qualitySessionStarted).put("captured_ms",now).put("status",status)
            .put("scope","active markets only; current segment max 120 minutes; first-inspection session counters since activation; not exchange-wide completeness")
            .put("reconciled_rows_inserted_session",flowArchived).put("ingress_blocked_mask",ingressGaps.get()).put("rolling_observation_status",observationStatus).put("automatic_feature_status",automaticFeatureStatus).put("live_pressure_status",livePressureStatus).put("autoscalp_audit",autoAudit.json(now)).put("agent_lanes_quiesced",agents.terminated()).put("agent_lanes",agents.json()).put("pressure_compaction",pressureCompactionStatus).put("scenario_event_status",scenarioEventStatus).put("scenario_events_saved_session",scenarioRecorded).put("scenario_events_pending",scenarioPending.size()).put("scenario_events_dropped",scenarioDropped).put("evaluation_session",evaluationAudit.json()).put("model_attempt_status",attemptStatus).put("actual_cohort_status",cohortStatus).put("shadow_status",lifecycleStatus).put("shadow_task",researchTasks.state(ResearchTaskGraph.Node.SHADOW).name()).put("shadow_confirmed",confirmedShadow).put("termination_reason",terminationReason).put("network_performance",finalNetworkPerformance==null?org.json.JSONObject.NULL:finalNetworkPerformance).put("chart_cpu_sample",lastChartPerformance==null?org.json.JSONObject.NULL:lastChartPerformance).put("resource_sample",deviceBudget.json()).put("sqlite_write_latency",writeLatency.snapshot().json()).put("engine_snapshot_latency",snapshotLatency.snapshot().json()).put("bar_writer_wait",barWriterWait.snapshot().json()).put("bar_publish_wait",barPublishWait.snapshot().json()).put("live_snapshot_lock_wait",liveSnapshotWait.snapshot().json()).put("live_snapshot_build",liveSnapshotBuild.snapshot().json()).put("view_build",viewBuild.snapshot().json()).put("flow_write_latency",flowWriteLatency.snapshot().json()).put("publication_store_wait",publicationStoreWait.snapshot().json()).put("publication_market_wait",publicationMarketWait.snapshot().json()).put("publication_market_hold",publicationMarketHold.snapshot().json()).put("markets",rows);
    }
    public synchronized String diagnostics(long now){return diagnostics(now,true);}
    /** Full or compact diagnostics for the operator. */
    public synchronized String diagnostics(long now,boolean verboseFeed){
        StringBuilder s=new StringBuilder(BuildIdentity.report()).append("\n").append(overview(now));Runtime rt=Runtime.getRuntime();s.append("\nFlow: ").append(flowArchived).append(" новых сверенных минут в SQLite за сессию").append("\nJava heap: ").append((rt.totalMemory()-rt.freeMemory())/1048576).append(" / ").append(rt.maxMemory()/1048576).append(" MiB (не полный RSS)");for(Feed f:feeds.values()){s.append("\n\n").append(f.market.id).append(" | ").append(f.instrument.view().label(now,SystemClock.elapsedRealtime())).append(" | ").append(f.ack).append(" | ").append(f.rest).append(" | liq=").append(f.market.category.equals("linear")?f.liqAck:"n/a").append(" | ").append(f.error).append(" | bars=").append(f.bars.size()).append(" | quoteAge=").append(latestQuote(f)==null?"—":now-latestQuote(f).event).append(" | bookDepth=").append(freshQuote(f,now)==null?"—":freshQuote(f,now).depth);if(verboseFeed)s.append("\n  ").append(f.flow.coverage(now,f.bars).report()).append("\n  ").append(f.flowCoverage.summary()).append("\n  Auto archive: ").append(f.historyProgressStatus).append(f.historyProgress==null?"":" · "+f.historyProgress.summary());for(Quote q:new Quote[]{f.top,f.quote})if(q!=null)s.append(" | L").append(q.depth).append(" publish=").append(q.publishedAt).append(" cts=").append(q.matchingAt==0?"—":Long.toString(q.matchingAt)).append(" recv=").append(q.received).append(" seq=").append(q.sequence).append(" u=").append(q.updateId);for(FeedTelemetry.Observation o:f.telemetry.snapshot(SystemClock.elapsedRealtime())){if(verboseFeed)s.append("\n  ").append(o.summary());else s.append(" | ").append(o.compact());}if("linear".equals(f.market.category)){DerivativeState.Snapshot d=f.derivatives.snapshot(now);for(DerivativeState.Field field:DerivativeState.Field.values()){DerivativeState.Observation o=d.get(field);s.append(" | ").append(field.name()).append("=").append(o.quality).append("@").append(o.publishedAt==0?"—":Long.toString(o.publishedAt));}}}
        for(String category:Arrays.asList("spot","linear"))s.append("\nWS ").append(category).append(" · notices=").append(wsNoticeCounts.getOrDefault(category,0L)).append(" · ").append(wsNotices.getOrDefault(category,"—"));
        return s.append("\n").append(qualityFileStatus).append("\n").append(observationStatus).append("\n").append("Live pressure: ").append(livePressureStatus).append("\n").append(agents.report()).append("\n").append(deviceBudget.report()).append("\nSQLite M1 ").append(writeLatency.snapshot().report()).append("\nSnapshot incl. lock wait ").append(snapshotLatency.snapshot().report()).append(" · ingress blocked mask=").append(ingressGaps.get()).append("\n").append(attemptStatus).append("\n").append(cohortStatus).append("\n").append(NativeKnn.report()).append("\n").append(cacheReport).append("\n").append(qualityReport).append("\n").append(ResearchEvidence.report(scalpResult,microResult,forecasts.get(scalpId),now)).append("\n").append(hypothesisReport).append("\n").append(graphReport).append("\n").append(ledgerReport).append("\n").append(hypothesisScheduler==null?"L09 · isolated test":hypothesisScheduler.report()).append("\n").append(experienceReport).append("\n").append(lifecycleStatus).append("\n").append(researchTasks.report()).append("\nВычислительные задачи:").append(supervisor.report()).toString();
    }
    /** Sample every active instrument in the existing live lane. Copy only actual recent observations.
     * No additional network clients, no model consumption, no database I/O under Engine monitor. */
    /** Display-only read on snapshot worker, outside Engine monitor. */
    public com.enaclee.enaverse.data.ChartEvidence chartEvidence(String market,long now){return chartEvidence(market,now,false);}
    public com.enaclee.enaverse.data.ChartEvidence chartEvidence(String market,long now,boolean pair){
        synchronized(chartEvidenceLock){
            long elapsed=SystemClock.elapsedRealtime();
            if(closed||observationArchive==null)return com.enaclee.enaverse.data.ChartEvidence.empty(market,now,"ARCHIVE_UNAVAILABLE");
            if(chartEvidenceCache!=null&&(!pair||chartEvidencePaired)&&market.equals(chartEvidenceCache.market)&&now>=chartEvidenceCache.readAt&&elapsed>=chartEvidenceReadElapsed&&elapsed-chartEvidenceReadElapsed<15000)return chartEvidenceCache;
            synchronized(observationArchive){
                if(closed)return com.enaclee.enaverse.data.ChartEvidence.empty(market,now,"ARCHIVE_UNAVAILABLE");
                try{chartEvidenceCache=com.enaclee.enaverse.data.ChartEvidence.read(observationArchive,market,now,pair);}
                catch(Exception ex){chartEvidenceCache=com.enaclee.enaverse.data.ChartEvidence.empty(market,now,"READ_FAILED");}
            }
            chartEvidencePaired=pair;chartEvidenceReadElapsed=elapsed;return chartEvidenceCache;
        }
    }
    private volatile String pressureCompactionStatus="NOT_RUN";
    private void compactPressureArchive(){if(qualityContext==null||closed||Thread.currentThread().isInterrupted())return;try{pressureCompactionStatus=com.enaclee.enaverse.data.LivePressureArchive.compact(qualityContext,System.currentTimeMillis());}catch(Exception e){pressureCompactionStatus="FAILED "+e.getClass().getSimpleName();}}
    private void captureObservationArchive(){
        if(observationArchive==null||closed||Thread.currentThread().isInterrupted())return;
        final List<com.enaclee.enaverse.data.MarketObservationArchive.Input> rows=new ArrayList<>();final long now;
        synchronized(this){
            now=System.currentTimeMillis();long minute=now/MIN;
            if(closed||minute<=observationMinute)return;
            observationMinute=minute;long elapsed=SystemClock.elapsedRealtime();
            for(Feed f:feeds.values()){
                boolean blocked=ingressBlocked(f);
                rows.add(new com.enaclee.enaverse.data.MarketObservationArchive.Input(f.market.id,now,elapsed,
                    blocked?null:freshQuote(f,now),blocked?null:f.book.levels(now,elapsed),f.derivatives.snapshot(now),f.instrument.view(),
                    blocked?Collections.emptyList():f.flow.archiveMinutes(now,f.bars),blocked));
            }
        }
        try{
            synchronized(observationArchive){if(closed)return;observationStatus=observationArchive.append(rows,System.currentTimeMillis(),com.enaclee.enaverse.BuildConfig.SOURCE_SHA).report();}
        }catch(Exception e){observationStatus="Rolling observations unavailable: "+e.getClass().getSimpleName();}
    }
    private void computeFlow(){
        final long now=System.currentTimeMillis();final long epoch;Map<String,List<OrderFlow.Sample>> data=new LinkedHashMap<>();
        synchronized(this){if(closed||ingressGaps.get()!=0||now/MIN==flowAt/MIN)return;epoch=feedEpoch;for(Feed f:feeds.values())data.put(f.market.id,f.flow.settled(now,f.bars));}
        List<String> keys=new ArrayList<>(data.keySet());Map<String,Map<String,Double>> graph=new HashMap<>();for(String key:keys)graph.put(key,new LinkedHashMap<>());
        for(int i=0;i<keys.size();i++)for(int j=i+1;j<keys.size();j++){
            String a=keys.get(i),b=keys.get(j);Double r=supervisor.run(StageMonitor.Task.FLOW,()->OrderFlow.settledCorrelation(data.get(a),data.get(b)));
            if(r!=null&&Double.isFinite(r)){graph.get(a).put(b,r);graph.get(b).put(a,r);}
        }
        synchronized(this){if(closed||epoch!=feedEpoch||ingressGaps.get()!=0)return;}
        // Settled observed flow belongs to the captured historical interval. It remains evidence
        // even if the current selection changes during the commit; only current graph publication is gated.
        final int written;long start=System.nanoTime();
        try{synchronized(store){if(closed)return;written=store.writeFlow(data,System.currentTimeMillis());}}
        finally{flowWriteLatency.add(System.nanoTime()-start);}
        synchronized(this){flowArchived+=written;if(closed||epoch!=feedEpoch||ingressGaps.get()!=0)return;flowGraph.clear();for(String k:keys)flowGraph.put(k,Collections.unmodifiableMap(graph.get(k)));flowAt=now;}changed();
    }
    private void calculate(){
        final Map<String,Market> ms=new LinkedHashMap<>();final Map<String,NavigableMap<Long,Bar>> hist=new LinkedHashMap<>();final long rev,epoch;
        long snapStart=System.nanoTime();synchronized(this){if(closed||(computed==revision&&System.currentTimeMillis()-lastComputedAt<60000))return;rev=revision;epoch=feedEpoch;for(Feed f:feeds.values()){ms.put(f.market.id,f.market);hist.put(f.market.id,Collections.unmodifiableNavigableMap(new TreeMap<>(f.bars)));}}snapshotLatency.add(System.nanoTime()-snapStart);
        evaluationAudit.begin(EvaluationAudit.Family.FORECAST);EvaluationAudit.Exit exit=EvaluationAudit.Exit.DISCARDED_BEFORE_DECISION;
        try{
        long started=System.nanoTime();long now=System.currentTimeMillis();Map<String,PriceActivity.Result> aa=new HashMap<>();Map<String,List<MarketContext.Frame>> tf=new HashMap<>();Map<String,MarketContext.Retest> rt=new HashMap<>();Map<String,Structure.Result> ss=new HashMap<>();Map<String,Forecast.Result> ff=new HashMap<>();Map<String,Map<String,CrossMarket.Edge>> cc=new HashMap<>();Map<String,LevelStudy> ls=new HashMap<>();Map<String,MarketLinkStudy.Result> links=new HashMap<>();
        final long conflicts=store.conflictRevision();
        // Read lineage outside the market monitor, releasing Store after each source.
        // Never mix the raw display data with the model's cache, levels or input hash.
        DecisionHistory history=DecisionHistory.forecast(now,hist,(market,start,stop)->{
            synchronized(store){
                if(closed||Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                return store.lifecycleRows(market,start,stop);
            }
        });
        List<Market> list=new ArrayList<>(ms.values());FeatureCache cache=new FeatureCache(ms,history.bars);Map<String,DataQuality.Result> quality=new LinkedHashMap<>();Map<String,ResearchActivityPolicy.State> admission=new LinkedHashMap<>();
        for(Market m:list){
            if(closed||Thread.currentThread().isInterrupted())return;
            NavigableMap<Long,Bar> h=hist.get(m.id);DataQuality.Result qr=supervisor.run(StageMonitor.Task.QUALITY,()->DataQuality.inspect(h,now));if(qr!=null)quality.put(m.id,qr);ResearchActivityPolicy.State active=ResearchActivityPolicy.classify(h,now);admission.put(m.id,active);cc.put(m.id,new LinkedHashMap<>());if(active!=ResearchActivityPolicy.State.ACTIVE){if(m.target)evaluationAudit.decision(EvaluationAudit.Family.FORECAST,"SKIP_"+active.name());continue;}List<Bar> tail=Structure.tail(h,600);Structure.Result s=supervisor.run(StageMonitor.Task.STRUCTURE,()->Structure.analyze(tail));if(s!=null)ss.put(m.id,s);
            MarketLinkStudy.Result link=supervisor.run("btc-link-study",()->MarketLinkStudy.compute(m,h,hist.get(m.category+":BTCUSDT"),now));if(link!=null)links.put(m.id,link);
            List<Bar> longTail=Structure.tail(h,4500);LevelStudy lsResult=supervisor.run(StageMonitor.Task.LEVELS,()->LevelStudy.compute(longTail));if(lsResult!=null)ls.put(m.id,lsResult);List<MarketContext.Frame> frameResult=supervisor.run(StageMonitor.Task.FRAMES,()->MarketContext.frames(longTail));if(frameResult!=null)tf.put(m.id,frameResult);MarketContext.Retest rr=supervisor.run(StageMonitor.Task.RETEST,()->MarketContext.retest(tail));if(rr!=null)rt.put(m.id,rr);PriceActivity.Result activity=supervisor.run(StageMonitor.Task.ACTIVITY,()->PriceActivity.compute(Structure.tail(h,1440)));if(activity!=null)aa.put(m.id,activity);cc.put(m.id,new LinkedHashMap<>());
            if(m.target){
                if(h.isEmpty())evaluationAudit.decision(EvaluationAudit.Family.FORECAST,"NO_HISTORY_BEFORE_CALCULATION");
                else{
                    Forecast.Result result=supervisor.run(StageMonitor.Task.FORECAST,()->
                        Forecast.compute(ms,history.bars,m,now,Structure.analyze(Structure.tail(history.bars.get(m.id),600)),
                            cache,history.forecastGate(m.id)));
                    if(result!=null)ff.put(m.id,result);
                    else evaluationAudit.decision(EvaluationAudit.Family.FORECAST,"CALCULATION_NO_RESULT");
                }
            }
        }
        // Each unordered edge computed once; both views receive the same estimate with opposite lag orientation.
        for(int i=0;i<list.size();i++)for(int j=i+1;j<list.size();j++){
            if(closed||Thread.currentThread().isInterrupted())return;Market m=list.get(i),n=list.get(j);NavigableMap<Long,Bar> a=hist.get(m.id),b=hist.get(n.id);if(a.isEmpty()||b.isEmpty()||admission.get(m.id)!=ResearchActivityPolicy.State.ACTIVE||admission.get(n.id)!=ResearchActivityPolicy.State.ACTIVE)continue;
            long end=Math.min(a.lastKey(),b.lastKey());if(now-end-MIN>120000)continue;
            CrossMarket.Edge edge=supervisor.run(StageMonitor.Task.CROSS,()->cache.edge(m.id,n.id,end));if(edge!=null){cc.get(m.id).put(n.id,edge);cc.get(n.id).put(m.id,edge.reverse());}
        }
        ModelInputIdentity input=ff.isEmpty()?null:captureIdentity(ms,history.bars,now);
        List<ModelAttemptJournal.Event> observed=new ArrayList<>();
        // Score is retrospective evidence, not an admission criterion. Read outside market lock.
        Map<String,String> retrospective=new HashMap<>();
        synchronized(store){if(closed)return;for(String id:ff.keySet()){if(Thread.currentThread().isInterrupted())return;retrospective.put(id,store.score(id));}}
        synchronized(this){
            if(closed||epoch!=feedEpoch||rev!=revision||conflicts!=store.conflictRevision()||ingressGaps.get()!=0)return;cacheReport=cache.report();qualityReport=DataQuality.report(quality)+"\nResearch CPU admission: "+admission;structures.clear();structures.putAll(ss);btcLinks.clear();btcLinks.putAll(links);correlations.clear();correlations.putAll(cc);studies.clear();studies.putAll(ls);activities.clear();activities.putAll(aa);frames.clear();frames.putAll(tf);retests.clear();retests.putAll(rt);computed=rev;computeError="";computeMs=(System.nanoTime()-started)/1000000;computeCount++;lastComputedAt=System.currentTimeMillis();
            forecasts.keySet().retainAll(ff.keySet());
        }
        // Release both locks between markets; recheck the original calculation identity
        // after any disk wait. Already committed decisions still reach the sidecar.
        boolean anyDecision=false,complete=true;
        for(Map.Entry<String,Forecast.Result> x:ff.entrySet()){
            String id=x.getKey();Forecast.Result r=x.getValue();
            boolean mayWrite=r.available()&&r.historicalPathPassed()&&input!=null&&r.membership()!=null;
            boolean admitted=publicationAdmission(mayWrite,()->{
                if(closed||Thread.currentThread().isInterrupted()||epoch!=feedEpoch||rev!=revision||conflicts!=store.conflictRevision()||ingressGaps.get()!=0){computed=-1;return false;}
                Feed f=feeds.get(id);long at=System.currentTimeMillis();
                Forecast.Result old=forecasts.get(id);
                // Keep the original curve immutable until its horizon expires; never replace it with a revised calculation.
                if(old!=null&&old.available()&&Objects.equals(published.get(id),old.origin)&&at<old.origin+Forecast.H*MIN){evaluationAudit.decision(EvaluationAudit.Family.FORECAST,"RETAINED_EXISTING_PUBLICATION");scores.put(id,retrospective.getOrDefault(id,"Ожидание"));return true;}
                String reason=r.state;double anchor=0;
                if(r.available()){
                    if(!r.historicalPathPassed())reason="HORIZON_SCREEN_NOT_PASSED";
                    else if(f==null||f.bars.isEmpty()||f.bars.lastKey()+MIN!=r.origin)reason="ORIGIN_CHANGED";
                    else if(f.instrument.view().blocksResearch(at))reason="INSTRUMENT_BLOCKED";
                    else if(freshQuote(f,at)==null)reason="QUOTE_UNAVAILABLE";
                    else if(input==null||r.membership()==null)reason="PROVENANCE_UNAVAILABLE";
                    else if(mayWrite&&store.forecastWithEvidence(id,r,at,f.bars.lastEntry().getValue().c,now,input)){
                        published.put(id,r.origin);forecasts.put(id,r);reason="PUBLISHED";anchor=f.bars.lastEntry().getValue().c;
                    }else reason="JOURNAL_REJECTED";
                    if(!"PUBLISHED".equals(reason)){forecasts.put(id,r.withheld("WAITING_FOR_PROSPECTIVE_JOURNAL"));if(at>=r.origin&&at-r.origin<25000)computed=-1;}
                }else forecasts.put(id,r);
                addAttempt(observed,"FORECAST",id,reason,"forecast-legacy",now,hist.get(id).lastKey()+MIN,at,r.train,r.test,anchor,r.low,r.median,r.high,r.membership());
                scores.put(id,retrospective.getOrDefault(id,"Ожидание"));return true;
            });
            if(!admitted){complete=false;break;}anyDecision=true;
        }
        persistAttempts(observed,input);if(complete||anyDecision)exit=EvaluationAudit.Exit.DECISION_STAGE_FINISHED;changed();
        }catch(java.util.concurrent.CancellationException ex){exit=EvaluationAudit.Exit.INTERRUPTED;}
        catch(RuntimeException|Error ex){exit=EvaluationAudit.Exit.FAILED;throw ex;}finally{evaluationAudit.end(EvaluationAudit.Family.FORECAST,exit==EvaluationAudit.Exit.DISCARDED_BEFORE_DECISION&&Thread.currentThread().isInterrupted()?EvaluationAudit.Exit.INTERRUPTED:exit);}
    }
    /** Drain scheduled producers before the final export checkpoint; expose timeout, do not claim completeness. */
    public void quiesceForFinalSnapshot(){agents.close();}
    public boolean producersTerminated(){return agents.terminated();}
    @Override public void close(){
        synchronized(this){closed=true;listener=()->{};}agents.close();
        finishScenarioEvents();synchronized(scenarioFlushLock){scenarioEvents.close();}
        if(backgroundResearch!=null)synchronized(backgroundResearch){backgroundResearch.close();}
        if(hypothesisScheduler!=null)hypothesisScheduler.close();
        if(lifecycle!=null)synchronized(lifecycle){lifecycle.close();}
        if(observationArchive!=null)synchronized(observationArchive){observationArchive.close();}
        synchronized(barCommitLock){synchronized(store){store.close();}}
        synchronized(ledger){ledger.close();}
        synchronized(regimeJournal){regimeJournal.close();}
        synchronized(prospectiveJournal){prospectiveJournal.close();}
        synchronized(modelAttempts){modelAttempts.close();}
        synchronized(actualCohort){actualCohort.close();}
    }
}
