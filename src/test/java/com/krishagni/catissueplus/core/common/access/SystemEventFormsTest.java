package com.krishagni.catissueplus.core.common.access;

import java.lang.reflect.*;
import java.util.*;
import org.junit.*;
import com.krishagni.catissueplus.core.administrative.domain.User;
import com.krishagni.catissueplus.core.administrative.domain.PermissibleValue;
import com.krishagni.catissueplus.core.biospecimen.domain.*;
import com.krishagni.catissueplus.core.biospecimen.events.SpecimenFormRecordDetail;
import com.krishagni.catissueplus.core.biospecimen.repository.*;
import com.krishagni.catissueplus.core.biospecimen.services.impl.*;
import com.krishagni.catissueplus.core.common.events.*;
import com.krishagni.catissueplus.core.common.util.AuthUtil;
import com.krishagni.catissueplus.core.de.domain.Form;
import com.krishagni.catissueplus.core.de.events.FormCtxtSummary;
import com.krishagni.catissueplus.core.de.repository.FormDao;
import com.krishagni.catissueplus.core.de.services.FormService;
import edu.common.dynamicextensions.domain.nui.Container;
import edu.common.dynamicextensions.domain.nui.StringTextField;
import edu.common.dynamicextensions.napi.FormData;
import krishagni.catissueplus.beans.*;
import static org.junit.Assert.*;

public class SystemEventFormsTest {
  private SystemEventFormService service;
  private Specimen specimen;
  private final Map<String,List<FormCtxtSummary>> contexts=new HashMap<>();
  private final List<FormData> saved=new ArrayList<>();
  private final Map<String,FormRecordEntryBean> records=new HashMap<>();
  private FormContextBean context;
  private Object oldContent;
  private int locks;

  @Before public void setup() throws Exception {
    var user=new User(); user.setId(1L); user.setType(User.Type.SUPER); AuthUtil.setCurrentUser(user);
    Field singleton=field(ProtocolContentAccess.class,"instance"); oldContent=singleton.get(null);
    var cp=new CollectionProtocol(); cp.setId(1L);
    var cpr=new CollectionProtocolRegistration(); cpr.setCollectionProtocol(cp);
    var visit=new Visit(); visit.setRegistration(cpr);
    specimen=new Specimen() {
      @Override public boolean hasPhiFields(){return false;}
      @Override public boolean isStorageSiteBasedAccessRightsEnabled(){return false;}
    };
    specimen.setId(12L); specimen.setCollectionProtocol(cp); specimen.setVisit(visit);
    specimen.setLineage("New"); specimen.setCollectionStatus("Collected");
    var quality=new PermissibleValue(); quality.setValue("Acceptable"); specimen.setReceivedQuality(quality);
    var container=new Container(); container.setId(42L); container.setName("ReceiptDetails"); container.setCaption("Receipt details");
    var required=new StringTextField(); required.setName("notes"); required.setUserDefinedName("notes"); required.setCaption("Notes"); required.setMandatory(true); container.addControl(required);
    context=new FormContextBean(); context.setIdentifier(5L); context.setContainerId(42L); context.setCpId(1L); context.setEntityType(SystemEventForms.type(SystemEventForms.RECEIPT));
    contexts.put("1:"+context.getEntityType(),List.of(summary(42,5)));
    FormDao forms=proxy(FormDao.class,(name,args)->switch(name){
      case "getFormContexts" -> contexts.getOrDefault(args[0]+":"+args[1],List.of());
      case "getFormById" -> definition((Long)args[0],"ReceiptDetails");
      case "getFormByName" -> definition(2L,(String)args[0]);
      case "getSystemEventRecords" -> records.containsKey(args[0]+":"+args[1]+":"+args[2]) ? List.of(records.get(args[0]+":"+args[1]+":"+args[2])) : List.of();
      case "getFormCtxtId" -> 2L;
      case "getRecordEntry" -> args[1].equals(specimen.getId()) && args[2].equals(99L) ? new FormRecordEntryBean() : null;
      case "isSystemForm" -> false;
      default -> throw new AssertionError(name);
    });
    SpecimenDao specimens=proxy(SpecimenDao.class,(name,args)->{
      if(name.equals("getById")) return specimen.getId().equals(args[0])?specimen:null;
      if(name.equals("lockForQuantityUpdate")){locks++;return null;}
      throw new AssertionError(name);
    });
    DaoFactory daos=proxy(DaoFactory.class,(name,args)->name.equals("getSpecimenDao")?specimens:null);
    var content=new ProtocolContentAccess(); set(content,"daos",daos); set(content,"eventFormDao",forms);
    set(content,"rbacDaos",proxy(com.krishagni.rbac.repository.DaoFactory.class,(name,args)->null)); singleton.set(null,content);
    service=new SystemEventFormService(){@Override protected Container getForm(Long id){return container;}};
    set(service,"formDao",forms); set(service,"daoFactory",daos);
    set(service,"formSvc",proxy(FormService.class,(name,args)->{
      if(!name.equals("saveBulkFormData")) throw new AssertionError(name);
      List<FormData> data=((RequestEvent<List<FormData>>)args[0]).getPayload();
      for(var row:data){row.validate(); row.getAppData().put("object",specimen); saved.add(row);}
      return ResponseEvent.response(data);
    }));
  }
  @After public void cleanup() throws Exception {AuthUtil.clearCurrentUser(); field(ProtocolContentAccess.class,"instance").set(null,oldContent);}

  @Test public void receiptFieldsBelongToTheirSpecimenAndDiscardClientIdentity() {
    var input=input(42,5,Map.of("notes","Received cold","id",900,"recordId",900,"appData",Map.of("objectId",900)));
    service.save(specimen,SystemEventForms.RECEIPT,0L,List.of(input));
    assertEquals(1,saved.size()); assertEquals(12L,saved.get(0).getAppData().get("objectId"));
    assertEquals(0L,saved.get(0).getAppData().get("systemEventId")); assertNull(saved.get(0).getRecordId());
    assertEquals("Received cold",saved.get(0).getFieldValue("notes").getValue()); assertTrue(locks>0);
  }
  @Test public void requiredFieldsAreCheckedEvenIfTheCallerOmitsTheForm() {
    assertThrows(RuntimeException.class,()->service.save(specimen,SystemEventForms.RECEIPT,0L,null)); assertTrue(saved.isEmpty());
  }
  @Test public void existingFieldsArePreservedWhenAnotherOperationOmitsThem() {
    records.put("5:12:0",entry(77)); service.save(specimen,SystemEventForms.RECEIPT,0L,null); assertTrue(saved.isEmpty());
    service.save(specimen,SystemEventForms.RECEIPT,0L,List.of(input(42,5,Map.of("notes","Corrected"))));
    assertEquals(Long.valueOf(77),saved.get(0).getRecordId());
  }
  @Test public void foreignAndUnconfiguredFormsAreRejected() {
    assertThrows(RuntimeException.class,()->service.save(specimen,SystemEventForms.RECEIPT,0L,List.of(input(42,99,Map.of("notes","x")))));
    assertThrows(RuntimeException.class,()->service.save(specimen,SystemEventForms.RECEIPT,0L,List.of(input(43,5,Map.of("notes","x")))));
    context.setCpId(2L); assertThrows(RuntimeException.class,()->service.validateWrite(context,12L,0L,null)); assertTrue(saved.isEmpty());
  }
  @Test public void directWritesCannotChangeEventOccurrenceOrExistingRecordIdentity() {
    assertThrows(RuntimeException.class,()->service.validateWrite(context,12L,123L,null));
    records.put("5:12:0",entry(77));
    assertThrows(RuntimeException.class,()->service.validateWrite(context,12L,0L,78L));
    assertThrows(RuntimeException.class,()->service.validateWrite(context,12L,0L,null));
    service.validateWrite(context,12L,0L,77L);
  }
  @Test public void receiptFieldsCannotBeRecordedBeforeTheReceiptExists() {
    specimen.setReceivedQuality(null);
    assertThrows(RuntimeException.class,()->service.save(specimen,SystemEventForms.RECEIPT,0L,List.of(input(42,5,Map.of("notes","x"))))); assertTrue(saved.isEmpty());
  }
  @Test public void protocolAssociationOverridesTheGlobalAssociationWithoutMixingEvents() {
    contexts.put("-1:"+context.getEntityType(),List.of(summary(42,7)));
    assertEquals(5L,service.forms(1L,SystemEventForms.RECEIPT).get(0).getFormCtxtId().longValue());
    assertEquals("ReceiptDetails",service.forms(1L,SystemEventForms.RECEIPT).get(0).getFormCaption());
    assertTrue(service.forms(1L,SystemEventForms.COLLECTION).isEmpty());
    assertThrows(RuntimeException.class,()->SystemEventForms.type("MyCustomForm"));
  }
  @Test public void restrictedReceiptAlsoHidesItsAdditionalFormsAndDirectDataAccess() throws Exception {
    var user=AuthUtil.getCurrentUser(); user.setType(User.Type.NONE);
    var role=ProtocolContentAccessTest.role("Specimen",ProtocolContentAccessTest.rule(1L,"collection","form:42"));
    var roles=proxy(com.krishagni.rbac.repository.RoleDao.class,(name,args)->name.equals("hasContentPolicies")?true:List.of(role));
    set(ProtocolContentAccess.getInstance(),"rbacDaos",proxy(com.krishagni.rbac.repository.DaoFactory.class,(name,args)->roles));
    assertTrue(service.forms(1L,SystemEventForms.RECEIPT).isEmpty());
    assertFalse(ProtocolContentAccess.getInstance().isFormAllowed(context.getEntityType(),12L,42L));
    service.save(specimen,SystemEventForms.RECEIPT,0L,null); assertTrue(saved.isEmpty());
  }
  @Test public void repeatedEventsKeepTheirOwnRecords() {
    context.setEntityType(SystemEventForms.type("SpecimenTransferEvent"));
    contexts.clear(); contexts.put("1:"+context.getEntityType(),List.of(summary(42,5)));
    records.put("5:12:0",entry(77));
    service.save(specimen,"SpecimenTransferEvent",99L,List.of(input(42,5,Map.of("notes","Moved"))));
    assertNull(saved.get(0).getRecordId()); assertEquals(99L,saved.get(0).getAppData().get("systemEventId"));
    assertThrows(RuntimeException.class,()->service.save(specimen,"SpecimenTransferEvent",98L,List.of(input(42,5,Map.of("notes","Wrong occurrence")))));
  }
  @Test public void derivativesAndAliquotsUseTheirOwnProcessingFields() {
    context.setEntityType(SystemEventForms.type(SystemEventForms.PROCESSING));
    contexts.clear(); contexts.put("1:"+context.getEntityType(),List.of(summary(42,5)));
    specimen.setParentEvent(new SpecimenChildrenEvent());
    for(String lineage:List.of("Derived","Aliquot")) {
      specimen.setLineage(lineage);
      service.save(specimen,SystemEventForms.PROCESSING,0L,List.of(input(42,5,Map.of("notes",lineage))));
    }
    assertEquals(2,saved.size()); assertEquals("Derived",saved.get(0).getFieldValue("notes").getValue());
    assertEquals("Aliquot",saved.get(1).getFieldValue("notes").getValue());
  }
  private static Form definition(Long id,String name){var form=new Form(); form.setId(id); form.setName(name); form.setCaption(name); return form;}
  private static FormCtxtSummary summary(long id,long context){var form=new FormCtxtSummary(); form.setFormId(id); form.setFormCtxtId(context); return form;}
  private static FormRecordEntryBean entry(long id){var entry=new FormRecordEntryBean(); entry.setRecordId(id); entry.setActivityStatus(FormRecordEntryBean.Status.ACTIVE); return entry;}
  private static SpecimenFormRecordDetail input(long form,long context,Map<String,Object> data){var input=new SpecimenFormRecordDetail(); input.setFormId(form); input.setFormCtxtId(context); input.setData(data); return input;}
  private interface Call {Object invoke(String name,Object[] args);}
  @SuppressWarnings("unchecked") private static <T>T proxy(Class<T> type,Call call){return (T)Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(p,m,a)->call.invoke(m.getName(),a));}
  private static Field field(Class<?> type,String name)throws Exception{var field=type.getDeclaredField(name);field.setAccessible(true);return field;}
  private static void set(Object target,String name,Object value)throws Exception{Class<?> type=target.getClass();while(type!=null){try{field(type,name).set(target,value);return;}catch(NoSuchFieldException e){type=type.getSuperclass();}}throw new NoSuchFieldException(name);}
}
