/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gbif.ipt.mock;

import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.service.admin.impl.UserAccountManagerImpl;

import java.io.File;

import org.mockito.stubbing.Answer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * This class simulates a DataDir object and must only be used for Unit Tests purposes.
 */
public class MockDataDir {

  private static DataDir dataDir = mock(DataDir.class);
  private static String tempDir = System.getProperty("java.io.tmpdir");

  /**
   * The mock is shared, so stubs from an earlier test (e.g. a deleted @TempDir as the resources folder) are cleared.
   */
  public static DataDir buildMock() {
    reset(dataDir);
    setupMock();
    return dataDir;
  }

  /**
   * All the DataDir methods behavior must be configured in this place.
   */
  @SuppressWarnings("ResultOfMethodCallIgnored")
  private static void setupMock() {
    // user.xml is going to be located in temp directory.
    when(dataDir.configFile(UserAccountManagerImpl.PERSISTENCE_FILE))
        .thenReturn(new File(tempDir + File.separatorChar + UserAccountManagerImpl.PERSISTENCE_FILE));

    // resource.xml is going to be located in temp directory: tmpDir/shortName/resource.xml
    when(dataDir.resourceFile(any(Resource.class))).thenAnswer((Answer<File>) invocation -> {
      // create a file in OS temp directory named as shortName-resource.xml
      Resource resource = (Resource) invocation.getArguments()[0];

      if (resource != null && resource.getShortname() != null) {

        // create tmpDir/shortName folder
        File dir = new File(tempDir, resource.getShortname());
        if (!dir.exists()) {
          dir.mkdir();
        }

        // create tmpDir/shortName/resource.xml folder
        File f = new File(dir, DataDir.PERSISTENCE_FILENAME);
        if (!f.exists()) {
          f.createNewFile();
        }

        return f;
      } else {
        return null;
      }
    });

    // retrieve existing resource.xml file located inside tmpDir/shortName
    when(dataDir.resourceFile(anyString())).thenAnswer((Answer<File>) invocation -> {
      String shortname = (String) invocation.getArguments()[0];

      // retrieve resource folder
      File dir = new File(tempDir, shortname);
      if (dir.exists()) {
        File f = new File(dir, DataDir.PERSISTENCE_FILENAME);
        if (f.exists()) {
          return f;
        }
      }
      return null;
    });

    // phylogenetic tree files are located inside tmpDir/shortName/phylogenies
    when(dataDir.resourcePhylogeneticTreesDir(anyString())).thenAnswer((Answer<File>) invocation ->
        new File(new File(tempDir, (String) invocation.getArguments()[0]), DataDir.PHYLOGENETIC_TREES_DIR));
  }
}
