package com.krishagni.catissueplus.core.common.access;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.hibernate.query.Query;
import org.junit.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import com.krishagni.catissueplus.core.biospecimen.repository.impl.ParticipantDaoImpl;
import static org.junit.Assert.*;

/** Parse candidate queries with production mappings; intercept execution before any database access. */
public class ParticipantCandidateMappingTest {
  @Test public void candidateFiltersPermissionsAndPaginationUseValidMappings() throws Exception {
    Configuration configuration = new Configuration();
    configuration.setProperty("hibernate.dialect", "org.hibernate.dialect.MySQLDialect");
    configuration.setProperty("hibernate.boot.allow_jdbc_metadata_access", "false");
    configuration.setProperty("hibernate.hbm2ddl.auto", "none");
    configuration.setProperty("hibernate.query.startup_check", "false");
    configuration.setProperty("hibernate.integration.envers.enabled", "true");
    configuration.setProperty("org.hibernate.envers.track_entities_changed_in_revision", "true");
    configuration.setProperty("org.hibernate.envers.global_with_modified_flag", "true");
    var resolver = new PathMatchingResourcePatternResolver();
    configuration.addResource("com/krishagni/catissueplus/core/repository/hbm/filters.hbm.xml");
    for (String pattern:List.of("classpath*:com/**/*.hbm.xml", "classpath*:krishagni/catissueplus/**/*.hbm.xml")) {
      for (Resource resource:resolver.getResources(pattern)) {
        if (!"filters.hbm.xml".equals(resource.getFilename())) {
          try (var input=resource.getInputStream()) { configuration.addInputStream(input); }
        }
      }
    }
    AtomicInteger offset=new AtomicInteger(), limit=new AtomicInteger(), queries=new AtomicInteger();
    try (SessionFactory factory=configuration.buildSessionFactory(); Session session=factory.openSession()) {
      Session parser=(Session)Proxy.newProxyInstance(Session.class.getClassLoader(),new Class<?>[]{Session.class},(proxy,method,args)->{
        if (!method.getName().equals("createQuery")) return invoke(method,session,args);
        Query<?> parsed=(Query<?>)invoke(method,session,args);
        queries.incrementAndGet();
        return Proxy.newProxyInstance(Query.class.getClassLoader(),new Class<?>[]{Query.class},(queryProxy,queryMethod,queryArgs)->{
          switch(queryMethod.getName()) {
            case "setFirstResult": offset.set((Integer)queryArgs[0]); return queryProxy;
            case "setMaxResults": limit.set((Integer)queryArgs[0]); return queryProxy;
            case "list": return List.of();
            default: return invoke(queryMethod,parsed,queryArgs);
          }
        });
      });
      SessionFactory parserFactory=(SessionFactory)Proxy.newProxyInstance(SessionFactory.class.getClassLoader(),new Class<?>[]{SessionFactory.class},(proxy,method,args)->{
        if(method.getName().equals("getCurrentSession")) return parser;
        throw new AssertionError(method.getName());
      });
      ParticipantDaoImpl dao=new ParticipantDaoImpl(); dao.setSessionFactory(parserFactory);
      for (boolean useMrnSites:List.of(false,true)) {
        assertTrue(dao.getCandidates(1L,Map.of("cpr.participant.lastName","Palacios"),15,16,Set.of(SiteCpPair.make(1L,2L,1L)),useMrnSites).isEmpty());
        assertEquals(15,offset.get()); assertEquals(16,limit.get());
      }
      dao.getCandidates(1L,Map.of("cpr.participant.birthDate","1994-03-03","cpr.registrationDate","2026-11-26",
        "cpr.participant.empi","NRC-1","cpr.participant.uid","123","cpr.participant.firstName","Pedro",
        "cpr.participant.middleName","A","cpr.participant.lastName","Palacios","cpr.participant.emailAddress","p@example.test",
        "cpr.participant.phoneNumber","123456","cpr.participant.gender","Male"),0,16,Set.of(),false);
      dao.getCandidates(1L,Map.of("cpr.participant.pmis",List.of(Map.of("siteName","One","mrn","1"),Map.of("siteName","Two","mrn","2"))),0,16,Set.of(),false);
      assertEquals(4,queries.get());
    }
  }
  private static Object invoke(java.lang.reflect.Method method,Object target,Object[] args) throws Throwable {
    try { return method.invoke(target,args); } catch(InvocationTargetException error) { throw error.getCause(); }
  }
}
