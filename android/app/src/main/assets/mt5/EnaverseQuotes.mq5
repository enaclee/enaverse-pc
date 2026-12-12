// ENAVERSE quote-only sender. No trading functions, DLL imports or account credentials.
// Experimental: compile in MetaEditor and verify on the same phone before live use.
#property strict
#property version "1.00"
string PairingToken = "@TOKEN@";
uint PhonePort = @PORT@;
string ExpectedServer = "@SERVER@";
bool DemoSource = @DEMO@;
const string Instrument = "XAUUSD.s";
int connection = INVALID_HANDLE;
string incoming = "";
ulong lastAttempt = 0, observedAt = 0, lastRequest = 0;
long observedTime = 0, initialAge = 0;
double observedBid = 0, observedAsk = 0;

// One diagnostic per state transition, with no server name, token, or account details.
string previousStatus="";
void Report(string message) {
   if(previousStatus==message) return;
   previousStatus=message;
   Print("ENAVERSE: ",message);
}
void Disconnect() {
   if(connection != INVALID_HANDLE) SocketClose(connection);
   connection = INVALID_HANDLE; incoming = "";
}
bool SendLine(string value) {
   uchar bytes[];
   int length = StringToCharArray(value + "\n", bytes, 0, WHOLE_ARRAY, CP_UTF8) - 1;
   // A partial write closes the session; never resend an ambiguous message on that stream.
   if(length <= 0 || SocketSend(connection, bytes, (uint)length) != length) { Disconnect(); return false; }
   return true;
}
bool CorrectSource() {
   long mode = AccountInfoInteger(ACCOUNT_TRADE_MODE);
   return TerminalInfoInteger(TERMINAL_CONNECTED)
      && !MQLInfoInteger(MQL_TESTER) && !MQLInfoInteger(MQL_OPTIMIZATION)
      && AccountInfoString(ACCOUNT_SERVER) == ExpectedServer
      && mode == (DemoSource ? ACCOUNT_TRADE_MODE_DEMO : ACCOUNT_TRADE_MODE_REAL);
}
// Portable package only. The exported, standalone variant uses the embedded session.
bool fromFile=false;
ulong lastConfigCheck=0;
bool ReadSession() {
   int f=FileOpen("EnaversePhone.txt",FILE_READ|FILE_TXT|FILE_ANSI|FILE_SHARE_READ,0,CP_UTF8);
   if(f==INVALID_HANDLE) return false;
   long port=StringToInteger(FileReadString(f));
   string token=FileReadString(f),server=FileReadString(f),mode=FileReadString(f);
   FileClose(f);
   if(port<1 || port>65535 || StringLen(token)!=64 || StringLen(server)<1 ||
      StringLen(server)>96 || (mode!="DEMO" && mode!="REAL")) return false;
   if(PairingToken!=token || PhonePort!=port || ExpectedServer!=server || DemoSource!=(mode=="DEMO")) {
      Disconnect();
      PhonePort=(uint)port;
      PairingToken=token;
      ExpectedServer=server;
      DemoSource=(mode=="DEMO");
   }
   return true;
}
int OnInit() {
   fromFile=(PhonePort==0);
   if(fromFile && !ReadSession()) return INIT_PARAMETERS_INCORRECT;
   if(StringLen(PairingToken) != 64 || PhonePort == 0 || PhonePort > 65535
      || ExpectedServer == "" || MQLInfoInteger(MQL_TESTER) || MQLInfoInteger(MQL_OPTIMIZATION))
      return INIT_PARAMETERS_INCORRECT;
   // A first login may not be complete. Retry symbol selection after connection.
   if(!EventSetMillisecondTimer(100)) return INIT_FAILED;
   return INIT_SUCCEEDED;
}
void OnDeinit(const int reason) { EventKillTimer(); Disconnect(); }
void Reply(string request) {
   if(StringLen(request) < 3 || StringSubstr(request, 0, 2) != "P\t") { Disconnect(); return; }
   string sequence = StringSubstr(request, 2);
   for(int i=0; i<StringLen(sequence); i++) {
      ushort ch = StringGetCharacter(sequence, i);
      if(ch < '0' || ch > '9') { Disconnect(); return; }
   }
   if(StringLen(sequence) > 18 || !CorrectSource()) { Disconnect(); return; }
   MqlTick tick;
   if(!SymbolInfoTick(Instrument, tick) || tick.time_msc <= 0 || tick.bid <= 0 || tick.ask < tick.bid) {
      Disconnect(); return;
   }
   // Broker clock is retained as broker time, never converted to an assumed UTC timezone.
   long sourceClock = (long)TimeTradeServer() * 1000;
   if(sourceClock <= 0 || tick.time_msc - sourceClock > 2000) { Disconnect(); return; }
   long clockAge = sourceClock > tick.time_msc ? sourceClock - tick.time_msc : 0;
   ulong now = GetTickCount64();
   if(tick.time_msc != observedTime || tick.bid != observedBid || tick.ask != observedAsk) {
      observedTime=tick.time_msc; observedBid=tick.bid; observedAsk=tick.ask;
      observedAt=now; initialAge=clockAge;
   }
   long age = initialAge + (long)(now-observedAt);
   if(clockAge > age) age=clockAge;
   int digits=(int)SymbolInfoInteger(Instrument, SYMBOL_DIGITS);
   SendLine("Q\t" + sequence + "\t" + IntegerToString(tick.time_msc) + "\t"
      + DoubleToString(tick.bid,digits) + "\t" + DoubleToString(tick.ask,digits) + "\t" + IntegerToString(age));
}
void OnTimer() {
   if(fromFile && GetTickCount64()-lastConfigCheck>=2000) {
      if(!ReadSession()) { Disconnect(); return; }
      lastConfigCheck=GetTickCount64();
   }
   if(!CorrectSource()) {
      Report(TerminalInfoInteger(TERMINAL_CONNECTED) ? "Check server and DEMO/REAL mode" : "Waiting for MT5 broker connection");
      Disconnect(); return;
   }
   if(connection == INVALID_HANDLE) {
      ulong now=GetTickCount64();
      if(now-lastAttempt < 2000) return;
      lastAttempt=now;
      if(!SymbolSelect(Instrument,true)) { Report("XAUUSD.s unavailable on this server"); return; }
      connection=SocketCreate();
      if(connection == INVALID_HANDLE) { Report("Socket creation failed"); return; }
      if(!SocketTimeouts(connection,500,500) || !SocketConnect(connection,"127.0.0.1",PhonePort,500)) {
         Report("Check local receiver and allowlist http://127.0.0.1 in MT5. Error "+IntegerToString(GetLastError()));
         Disconnect(); return;
      }
      int digits=(int)SymbolInfoInteger(Instrument,SYMBOL_DIGITS);
      if(!SendLine("ENA1\t" + PairingToken + "\t" + ExpectedServer + "\t" + Instrument + "\t"
         + (DemoSource ? "DEMO" : "REAL") + "\tLIVE_TERMINAL\t" + IntegerToString(digits))) return;
      lastRequest=GetTickCount64();
   }
   if(!SocketIsConnected(connection)) { Disconnect(); return; }
   // Some socket stacks do not report a silent peer close immediately.
   if(GetTickCount64()-lastRequest > 5000) { Disconnect(); return; }
   uint available=SocketIsReadable(connection);
   if(available == 0) return;
   if(available > 128) { Disconnect(); return; }
   uchar bytes[];
   int count=SocketRead(connection,bytes,available,100);
   if(count <= 0) { Disconnect(); return; }
   incoming += CharArrayToString(bytes,0,count,CP_UTF8);
   if(StringLen(incoming) > 128) { Disconnect(); return; }
   int end=StringFind(incoming,"\n");
   if(end >= 0) {
      string request=StringSubstr(incoming,0,end);
      incoming=StringSubstr(incoming,end+1);
      lastRequest=GetTickCount64();
      Report("Local receiver connected. Checking XAUUSD.s quotes");
      Reply(request);
   }
}
