package com.krishagni.catissueplus.core.biospecimen.domain;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import com.krishagni.catissueplus.core.administrative.domain.User;
import com.krishagni.catissueplus.core.administrative.domain.Site;
import com.krishagni.catissueplus.core.administrative.domain.Institute;
import com.krishagni.catissueplus.core.biospecimen.events.ParticipantCandidateSearch;
import com.krishagni.catissueplus.core.biospecimen.repository.*;
import com.krishagni.catissueplus.core.biospecimen.services.impl.ParticipantServiceImpl;
import com.krishagni.catissueplus.core.common.TransactionalInterceptor;
import com.krishagni.catissueplus.core.common.access.AccessCtrlMgr;
import com.krishagni.catissueplus.core.common.events.RequestEvent;
import com.krishagni.catissueplus.core.common.service.ConfigurationService;
import com.krishagni.catissueplus.core.common.util.AuthUtil;
import com.krishagni.catissueplus.core.common.util.ConfigUtil;
import com.krishagni.rbac.common.errors.RbacErrorCode;
import com.krishagni.rbac.repository.SubjectDao;
import com.krishagni.rbac.domain.SubjectAccess;
import static org.junit.Assert.*;

public class ParticipantCandidateServiceTest {
  @Test public void searchRequiresPermissionsRejectsInvalidOffsetsAndReturnsAtMostFifteen() throws Exception {
    Map<Field,Object> restore=new HashMap<>();
    Object transactionAspect=null;
    Field template=field(TransactionalInterceptor.class,"txTmpl");
    Object previousTemplate=null;
    try {
      try {
        transactionAspect=TransactionalInterceptor.class.getMethod("aspectOf").invoke(null);
        previousTemplate=template.get(transactionAspect);
        ((TransactionalInterceptor)transactionAspect).setTransactionManager(new NoDatabaseTransactions());
      } catch(NoSuchMethodException unwoven) { }
      var cp=new CollectionProtocol(); cp.setId(1L); cp.setActivityStatus("Active");
      var institute=new Institute(); institute.setId(1L);
      var site=new Site(); site.setId(2L); site.setInstitute(institute);
      var cpSite=new CollectionProtocolSite(); cpSite.setSite(site); cp.getSites().add(cpSite);
      var dictionary=new CpWorkflowConfig.Workflow(); dictionary.setData(Map.of("candidateLookupFields",List.of("cpr.participant.lastName")));
      var workflows=new CpWorkflowConfig(); workflows.getWorkflows().put("dictionary",dictionary);
      CollectionProtocolDao protocols=proxy(CollectionProtocolDao.class,(name,args)->name.equals("getById")?cp:workflows);
      List<Object[]> calls=new ArrayList<>();
      ParticipantDao participants=proxy(ParticipantDao.class,(name,args)->{
        if (!name.equals("getCandidates")) throw new AssertionError(name);
        calls.add(args);
        List<Participant> result=new ArrayList<>();
        for(long i=1;i<=16;i++) {
          var participant=new Participant(); participant.setId(i); participant.setLastName("Palacios");
          var cpr=new CollectionProtocolRegistration(); cpr.setId(i); cpr.setParticipant(participant); cpr.setCollectionProtocol(cp);
          cpr.setActivityStatus("Active"); participant.getCprs().add(cpr); result.add(participant);
        }
        return result;
      });
      DaoFactory biospecimen=proxy(DaoFactory.class,(name,args)->name.equals("getCollectionProtocolDao")?protocols:participants);
      boolean[] createOnly={false};
      SubjectDao subjects=proxy(SubjectDao.class,(name,args)->{
        if(createOnly[0] && args.length==4 && List.of((String[])args[3]).contains("Create")) {
          var access=new SubjectAccess(); access.setSite(site); access.setCollectionProtocol(cp);
          return new ArrayList<>(List.of(access));
        }
        return new ArrayList<>();
      });
      var rbac=proxy(com.krishagni.rbac.repository.DaoFactory.class,(name,args)->subjects);
      var manager=AccessCtrlMgr.getInstance();
      Field singleton=field(AccessCtrlMgr.class,"instance"); restore.put(singleton,singleton.get(null));
      Field rbacField=field(AccessCtrlMgr.class,"daoFactory"), bsField=field(AccessCtrlMgr.class,"bsDaoFactory");
      Object previousRbac=rbacField.get(manager),previousBs=bsField.get(manager);
      rbacField.set(manager,rbac); bsField.set(manager,biospecimen);
      try {
        var config=new ConfigUtil(); field(ConfigUtil.class,"cfgSvc").set(config,proxy(ConfigurationService.class,(name,args)->name.equals("getStrSetting")?null:true));
        Field configSingleton=field(ConfigUtil.class,"instance"); restore.put(configSingleton,configSingleton.get(null)); configSingleton.set(null,config);
        var service=new ParticipantServiceImpl(); service.setDaoFactory(biospecimen);
        var input=new ParticipantCandidateSearch(); input.setCpId(1L); input.setFilters(Map.of("cpr.participant.lastName"," Palacios "));
        var user=new User(); user.setId(3L); user.setType(User.Type.NONE); user.setInstitute(institute); AuthUtil.setCurrentUser(user);
        var denied=service.searchCandidates(new RequestEvent<>(input));
        assertFalse(denied.isSuccessful()); assertTrue(denied.getError().containsError(RbacErrorCode.ACCESS_DENIED)); assertTrue(calls.isEmpty());
        var previewDenied=service.previewMpi(new RequestEvent<>(1L));
        assertFalse(previewDenied.isSuccessful()); assertTrue(previewDenied.getError().containsError(RbacErrorCode.ACCESS_DENIED));
        createOnly[0]=true;
        service.getCandidateFields(new RequestEvent<>(1L)).throwErrorIfUnsuccessful();
        var preview=service.previewMpi(new RequestEvent<>(1L));
        preview.throwErrorIfUnsuccessful(); assertNull(preview.getPayload()); assertTrue(calls.isEmpty());
        assertFalse(service.previewMpi(new RequestEvent<>(0L)).isSuccessful());
        denied=service.searchCandidates(new RequestEvent<>(input));
        assertFalse(denied.isSuccessful()); assertTrue(denied.getError().containsError(RbacErrorCode.ACCESS_DENIED)); assertTrue(calls.isEmpty());
        user.setType(User.Type.SUPER);
        input.setStartAt(1);
        assertFalse(service.searchCandidates(new RequestEvent<>(input)).isSuccessful()); assertTrue(calls.isEmpty());
        input.setStartAt(15);
        var response=service.searchCandidates(new RequestEvent<>(input)); response.throwErrorIfUnsuccessful();
        assertEquals(15,response.getPayload().candidates().size()); assertEquals(15,response.getPayload().pageSize());
        assertEquals(15,response.getPayload().startAt()); assertTrue(response.getPayload().haveMore());
        assertEquals(15,calls.get(0)[2]); assertEquals(16,calls.get(0)[3]);
        assertEquals(Map.of("cpr.participant.lastName","Palacios"),calls.get(0)[1]);
      } finally { rbacField.set(manager,previousRbac); bsField.set(manager,previousBs); }
    } finally {
      AuthUtil.clearCurrentUser();
      for(var entry:restore.entrySet()) entry.getKey().set(null,entry.getValue());
      if(transactionAspect!=null) template.set(transactionAspect,previousTemplate);
    }
  }
  private interface Call { Object invoke(String name,Object[] args); }
  @SuppressWarnings("unchecked") private static <T>T proxy(Class<T> type,Call call) {
    return (T)Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,method,args)->call.invoke(method.getName(),args));
  }
  private static Field field(Class<?> type,String name) throws Exception { Field field=type.getDeclaredField(name); field.setAccessible(true); return field; }
  private static class NoDatabaseTransactions extends AbstractPlatformTransactionManager {
    @Override protected Object doGetTransaction(){return new Object();}
    @Override protected void doBegin(Object transaction,TransactionDefinition definition){}
    @Override protected void doCommit(DefaultTransactionStatus status){}
    @Override protected void doRollback(DefaultTransactionStatus status){}
  }
}
